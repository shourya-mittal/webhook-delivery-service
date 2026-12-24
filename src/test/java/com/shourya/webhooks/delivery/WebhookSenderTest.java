package com.shourya.webhooks.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/** Sends real HTTP requests to a local server. No Spring and no database. */
@Timeout(10)
class WebhookSenderTest {

    private static final String PAYLOAD = "{\"z\":1,\"amount\":12345678901234567890.10}";

    private final WebhookSender sender = new WebhookSender(
            new DeliveryConfig().webhookHttpClient(),
            JsonMapper.shared(),
            new DeliveryProperties(10, Duration.ofMillis(500), Duration.ofSeconds(30),
                    3, Duration.ofSeconds(5), Duration.ofMinutes(15)));

    @Test
    void sendsASignedRequestThatTheReceiverCanVerify() throws Exception {
        try (var receiver = TestReceiver.replying(204)) {
            ClaimedDelivery delivery = deliveryTo(receiver.url());

            AttemptResult result = sender.send(delivery);

            assertThat(result.succeeded()).isTrue();
            assertThat(result.statusCode()).isEqualTo(204);

            var request = receiver.requests.getFirst();
            assertThat(request.body()).isEqualTo("{\"id\":\"" + delivery.eventId()
                    + "\",\"type\":\"order.created\",\"createdAt\":\"2026-12-25T10:00:00Z\",\"data\":" + PAYLOAD + "}");
            assertThat(request.headers().getFirst("Content-Type")).isEqualTo("application/json");
            assertThat(request.headers().getFirst("webhook-id")).isEqualTo(delivery.eventId().toString());

            long timestamp = Long.parseLong(request.headers().getFirst("webhook-timestamp"));
            assertThat(timestamp).isBetween(Instant.now().getEpochSecond() - 10, Instant.now().getEpochSecond());
            assertThat(request.headers().getFirst("webhook-signature"))
                    .isEqualTo(WebhookSigner.sign("test-secret", timestamp, request.body()));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 404, 500, 503})
    void otherStatusesAreFailures(int status) throws Exception {
        try (var receiver = TestReceiver.replying(status)) {
            AttemptResult result = sender.send(deliveryTo(receiver.url()));

            assertThat(result.succeeded()).isFalse();
            assertThat(result.statusCode()).isEqualTo(status);
            assertThat(result.error()).isEqualTo("HTTP " + status);
        }
    }

    @Test
    void redirectsAreFailuresAndAreNotFollowed() throws Exception {
        try (var target = TestReceiver.replying(200);
             var receiver = new TestReceiver(exchange -> {
                 exchange.getResponseHeaders().add("Location", target.url());
                 TestReceiver.reply(exchange, 307);
             })) {
            AttemptResult result = sender.send(deliveryTo(receiver.url()));

            assertThat(result.error()).isEqualTo("HTTP 307");
            assertThat(target.requests).isEmpty();
        }
    }

    @Test
    void aSlowReceiverTimesOut() throws Exception {
        try (var receiver = TestReceiver.replyingAfter(5_000, 200)) {
            AttemptResult result = sender.send(deliveryTo(receiver.url()));

            assertThat(result.error()).isEqualTo("timeout");
            assertThat(result.statusCode()).isNull();
            assertThat(result.durationMs()).isBetween(450, 2_000);
        }
    }

    @Test
    void anEndlessResponseBodyDoesNotHoldUpTheWorker() throws Exception {
        try (var receiver = new TestReceiver(exchange -> {
            exchange.sendResponseHeaders(200, 0);
            for (int i = 0; i < 100; i++) {
                exchange.getResponseBody().write('x');
                exchange.getResponseBody().flush();
                TestReceiver.pause(100);
            }
        })) {
            AttemptResult result = sender.send(deliveryTo(receiver.url()));

            assertThat(result.succeeded()).isTrue();
            assertThat(result.durationMs()).isLessThan(2_000);
        }
    }

    @Test
    void aReceiverThatIsDownIsAFailure() throws Exception {
        AttemptResult result = sender.send(deliveryTo("http://127.0.0.1:" + unusedPort() + "/hook"));

        assertThat(result.succeeded()).isFalse();
        assertThat(result.statusCode()).isNull();
        assertThat(result.error()).isNotBlank();
    }

    private static ClaimedDelivery deliveryTo(String url) {
        return new ClaimedDelivery(UUID.randomUUID(), UUID.randomUUID(), 1, UUID.randomUUID(),
                "order.created", PAYLOAD, Instant.parse("2026-12-25T10:00:00Z"), url, "test-secret");
    }

    private static int unusedPort() throws IOException {
        try (var socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
