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
    private static final Duration RETRY_DELAY = Duration.ofSeconds(5);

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
            assertThat(worker.processBatch()).as("not due yet").isZero();

            jdbc.sql("UPDATE deliveries SET next_attempt_at = now()").update();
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
    void aSecondWorkerSkipsALockedDeliveryInsteadOfWaiting() {
        submitEventFor("http://127.0.0.1/unused");

        transaction.executeWithoutResult(tx -> {
            assertThat(queue.claimDue(10, LEASE)).hasSize(1);
            // This transaction is still open, so the row is locked. Another thread uses another connection.
            List<ClaimedDelivery> second = assertTimeoutPreemptively(Duration.ofSeconds(5),
                    () -> CompletableFuture.supplyAsync(() -> queue.claimDue(10, LEASE)).get());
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
                    while (!(batch = queue.claimDue(5, LEASE)).isEmpty()) {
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
        ClaimedDelivery stalled = queue.claimDue(10, LEASE).getFirst();
        assertThat(queue.claimDue(10, LEASE)).as("the lease protects it").isEmpty();

        jdbc.sql("UPDATE deliveries SET locked_until = now() - interval '1 second'").update();
        ClaimedDelivery takenOver = queue.claimDue(10, LEASE).getFirst();
        assertThat(takenOver.id()).isEqualTo(stalled.id());
        assertThat(takenOver.attemptCount()).isEqualTo(2);

        assertThat(queue.saveResult(stalled, new AttemptResult(500, "HTTP 500", 1), RETRY_DELAY)).isFalse();
        assertThat(delivery()).containsEntry("status", "IN_FLIGHT");

        assertThat(queue.saveResult(takenOver, new AttemptResult(200, null, 1), RETRY_DELAY)).isTrue();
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

    /** The only row in the deliveries table. */
    private Map<String, Object> delivery() {
        return jdbc.sql("SELECT * FROM deliveries").query().singleRow();
    }
}
