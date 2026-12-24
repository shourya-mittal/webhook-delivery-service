package com.shourya.webhooks.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import com.shourya.webhooks.IntegrationTest;
import com.shourya.webhooks.WebhookDeliveryApplication;
import com.shourya.webhooks.endpoint.Endpoint;
import com.shourya.webhooks.endpoint.EndpointRepository;
import com.shourya.webhooks.event.CreateEventRequest;
import com.shourya.webhooks.event.EventService;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@IntegrationTest
class DeliveryWorkerIT {

    private static final Duration LEASE = Duration.ofSeconds(30);
    private static final int MAX_ATTEMPTS = 3; // the same as application-test.yaml

    @Autowired
    DeliveryWorker worker;

    @Autowired
    DeliveryQueue queue;

    @Autowired
    EventService events;

    @Autowired
    EndpointRepository endpoints;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    HikariDataSource dataSource;

    @Test
    void deliversAnEventAndLogsTheAttempt() throws Exception {
        try (var receiver = TestReceiver.replying(200)) {
            UUID eventId = submitEventFor(receiver.url());

            assertThat(worker.processBatch()).isEqualTo(1);

            assertThat(receiver.requests).hasSize(1);
            assertThat(receiver.requests.getFirst().headers().getFirst("webhook-id")).isEqualTo(eventId.toString());
            assertThat(delivery()).containsEntry("status", "SUCCEEDED").containsEntry("attempt_count", 1)
                    .containsEntry("locked_until", null).containsEntry("last_error", null);
            assertThat(jdbc.sql("SELECT status_code FROM attempts").query(Integer.class).list()).containsExactly(200);
            assertThat(worker.processBatch()).as("nothing left to do").isZero();
        }
    }

    @Test
    void aFailedDeliveryWaitsBeforeTheNextTry() throws Exception {
        try (var receiver = TestReceiver.replying(503)) {
            submitEventFor(receiver.url());

            worker.processBatch();

            assertThat(delivery()).containsEntry("status", "PENDING").containsEntry("last_error", "HTTP 503");
            assertThat(secondsUntilNextAttempt()).as("a random wait of up to 5s").isBetween(-1.0, 5.0);
            jdbc.sql("UPDATE deliveries SET next_attempt_at = now() + interval '1 minute'").update();
            assertThat(worker.processBatch()).as("not due yet").isZero();

            makeDue();
            assertThat(worker.processBatch()).as("due again").isEqualTo(1);
            assertThat(receiver.requests).hasSize(2);
        }
    }

    @Test
    void aTimeoutIsLoggedAsAFailedAttempt() throws Exception {
        try (var receiver = TestReceiver.replyingAfter(3_000, 200)) { // the test timeout is 500 ms
            submitEventFor(receiver.url());

            worker.processBatch();

            assertThat(delivery()).containsEntry("status", "PENDING").containsEntry("last_error", "timeout");
            assertThat(jdbc.sql("SELECT status_code, error FROM attempts").query().singleRow())
                    .containsEntry("status_code", null).containsEntry("error", "timeout");
        }
    }

    @Test
    void retriesUntilTheReceiverRecovers() throws Exception {
        var failuresLeft = new AtomicInteger(2);
        try (var receiver = new TestReceiver(
                exchange -> TestReceiver.reply(exchange, failuresLeft.getAndDecrement() > 0 ? 503 : 200))) {
            submitEventFor(receiver.url());

            for (int i = 0; i < 3; i++) {
                makeDue();
                worker.processBatch();
            }

            assertThat(delivery()).containsEntry("status", "SUCCEEDED").containsEntry("attempt_count", 3)
                    .containsEntry("last_error", null);
            assertThat(attemptStatusCodes()).containsExactly(503, 503, 200);
            assertThat(receiver.requests).extracting(r -> r.headers().getFirst("webhook-id"))
                    .as("every retry has the same id").hasSize(3).containsOnly(receiver.requests.getFirst()
                            .headers().getFirst("webhook-id"));
        }
    }

    @Test
    void aDeliveryIsDeadLetteredAfterItsLastAttempt() throws Exception {
        try (var receiver = TestReceiver.replying(500)) {
            submitEventFor(receiver.url());

            for (int i = 0; i < MAX_ATTEMPTS; i++) {
                assertThat(delivery()).containsEntry("status", "PENDING");
                makeDue();
                worker.processBatch();
            }

            assertThat(delivery()).containsEntry("status", "DEAD").containsEntry("attempt_count", 3)
                    .containsEntry("last_error", "HTTP 500").containsEntry("locked_until", null);
            assertThat(attemptStatusCodes()).containsExactly(500, 500, 500);

            makeDue();
            assertThat(worker.processBatch()).as("dead deliveries are left alone").isZero();
        }
    }

    @Test
    void aCrashedWorkersDeliveryIsRecovered() throws Exception {
        try (var receiver = TestReceiver.replying(200)) {
            submitEventFor(receiver.url());
            queue.claimDue(10, LEASE, MAX_ATTEMPTS); // this worker "crashes": it never saves a result
            assertThat(worker.processBatch()).as("the lease is still running").isZero();

            expireLease();
            worker.processBatch();

            assertThat(receiver.requests).hasSize(1);
            assertThat(delivery()).containsEntry("status", "SUCCEEDED").containsEntry("attempt_count", 2);
        }
    }

    @Test
    void aDeliveryThatKeepsCrashingWorkersIsDeadLettered() throws Exception {
        try (var receiver = TestReceiver.replying(200)) {
            submitEventFor(receiver.url());
            for (int i = 0; i < MAX_ATTEMPTS; i++) {
                assertThat(queue.claimDue(10, LEASE, MAX_ATTEMPTS)).hasSize(1);
                expireLease();
            }
            assertThat(queue.claimDue(10, LEASE, MAX_ATTEMPTS)).as("no attempts left").isEmpty();

            worker.processBatch();

            assertThat(receiver.requests).isEmpty();
            assertThat(delivery()).containsEntry("status", "DEAD")
                    .containsEntry("last_error", "worker stopped during the last attempt");
        }
    }

    @Test
    void aSecondWorkerSkipsALockedDeliveryInsteadOfWaiting() {
        submitEventFor("http://127.0.0.1/unused");

        transaction.executeWithoutResult(tx -> {
            assertThat(queue.claimDue(10, LEASE, MAX_ATTEMPTS)).hasSize(1);
            // This transaction is still open, so the row is locked. Another thread uses another connection.
            List<ClaimedDelivery> second = assertTimeoutPreemptively(Duration.ofSeconds(5),
                    () -> CompletableFuture.supplyAsync(() -> queue.claimDue(10, LEASE, MAX_ATTEMPTS)).get());
            assertThat(second).isEmpty();
        });
    }

    @Test
    void competingWorkersNeverClaimTheSameDelivery() throws Exception {
        int total = 200;
        endpoint("http://127.0.0.1/unused");
        for (int i = 0; i < total; i++) {
            submitEvent();
        }

        List<UUID> claimed = new ArrayList<>();
        try (var threads = Executors.newFixedThreadPool(4)) {
            List<Future<List<UUID>>> workers = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                workers.add(threads.submit(() -> {
                    List<UUID> mine = new ArrayList<>();
                    List<ClaimedDelivery> batch;
                    while (!(batch = queue.claimDue(5, LEASE, MAX_ATTEMPTS)).isEmpty()) {
                        batch.forEach(d -> mine.add(d.id()));
                    }
                    return mine;
                }));
            }
            for (var w : workers) {
                claimed.addAll(w.get());
            }
        }

        assertThat(claimed).hasSize(total).doesNotHaveDuplicates();
    }

    @Test
    void anExpiredLeaseLetsAnotherWorkerTakeOverAndTheLateResultIsIgnored() {
        submitEventFor("http://127.0.0.1/unused");
        ClaimedDelivery stalled = queue.claimDue(10, LEASE, MAX_ATTEMPTS).getFirst();
        assertThat(queue.claimDue(10, LEASE, MAX_ATTEMPTS)).as("the lease protects it").isEmpty();

        expireLease();
        ClaimedDelivery takenOver = queue.claimDue(10, LEASE, MAX_ATTEMPTS).getFirst();
        assertThat(takenOver.id()).isEqualTo(stalled.id());
        assertThat(takenOver.attemptCount()).isEqualTo(2);

        assertThat(queue.saveResult(stalled, new AttemptResult(500, "HTTP 500", 1),
                DeliveryStatus.PENDING, Duration.ZERO)).isFalse();
        assertThat(delivery()).containsEntry("status", "IN_FLIGHT");

        assertThat(queue.saveResult(takenOver, new AttemptResult(200, null, 1),
                DeliveryStatus.SUCCEEDED, Duration.ZERO)).isTrue();
        assertThat(delivery()).containsEntry("status", "SUCCEEDED");
        assertThat(jdbc.sql("SELECT count(*) FROM attempts").query(Integer.class).single())
                .as("both requests were really sent, so both are logged").isEqualTo(2);
    }

    @Test
    void theBackgroundWorkerFinishesItsRequestBeforeShuttingDown() throws Exception {
        try (var receiver = TestReceiver.replyingAfter(1_500, 200)) {
            submitEventFor(receiver.url());

            // A second copy of the app, with its background worker on.
            var app = new SpringApplicationBuilder(WebhookDeliveryApplication.class).run(
                    "--server.port=0", "--app.api-key=test-api-key", "--app.delivery.worker-enabled=true",
                    "--spring.datasource.url=" + dataSource.getJdbcUrl(),
                    "--spring.datasource.username=" + dataSource.getUsername(),
                    "--spring.datasource.password=" + dataSource.getPassword());
            try {
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    while (receiver.requests.isEmpty()) {
                        Thread.sleep(20);
                    }
                });
            } finally {
                app.close(); // the receiver hasn't replied yet
            }

            assertThat(delivery()).containsEntry("status", "SUCCEEDED").containsEntry("attempt_count", 1);
        }
    }

    private void endpoint(String url) {
        endpoints.save(new Endpoint(null, url, "test-secret", List.of()));
    }

    private UUID submitEvent() {
        var request = new CreateEventRequest("order.created", JsonMapper.shared().readTree("{\"orderId\": 1}"));
        return events.ingest(null, request).event().getId();
    }

    private UUID submitEventFor(String url) {
        endpoint(url);
        return submitEvent();
    }

    private void makeDue() {
        jdbc.sql("UPDATE deliveries SET next_attempt_at = now()").update();
    }

    private void expireLease() {
        jdbc.sql("UPDATE deliveries SET locked_until = now() - interval '1 second'").update();
    }

    private double secondsUntilNextAttempt() {
        return jdbc.sql("SELECT extract(epoch FROM next_attempt_at - now()) FROM deliveries")
                .query(Double.class).single();
    }

    private List<Integer> attemptStatusCodes() {
        return jdbc.sql("SELECT status_code FROM attempts ORDER BY id").query(Integer.class).list();
    }

    /** The only row in the deliveries table. */
    private Map<String, Object> delivery() {
        return jdbc.sql("SELECT * FROM deliveries").query().singleRow();
    }
}
