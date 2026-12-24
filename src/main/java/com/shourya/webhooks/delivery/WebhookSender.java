package com.shourya.webhooks.delivery;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonRawValue;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Sends one signed POST and reports how it went. It doesn't touch the database. */
@Component
class WebhookSender {

    private final HttpClient http;
    private final JsonMapper json;
    private final Duration timeout;

    WebhookSender(HttpClient http, JsonMapper json, DeliveryProperties properties) {
        this.http = http;
        this.json = json;
        this.timeout = properties.requestTimeout();
    }

    /** What the receiver gets. @JsonRawValue inserts the stored payload text unchanged. */
    private record Body(UUID id, String type, Instant createdAt, @JsonRawValue String data) {
    }

    AttemptResult send(ClaimedDelivery delivery) throws InterruptedException {
        long started = System.nanoTime();
        try {
            // Opening the body as a stream makes send() return once the headers arrive. We only need
            // the status, so we close it unread: a huge or endless response can't hold up the worker.
            HttpResponse<InputStream> response =
                    http.send(buildRequest(delivery), HttpResponse.BodyHandlers.ofInputStream());
            response.body().close();

            int status = response.statusCode();
            boolean ok = status >= 200 && status < 300;
            return new AttemptResult(status, ok ? null : "HTTP " + status, millisSince(started));
        } catch (HttpTimeoutException e) {
            return new AttemptResult(null, "timeout", millisSince(started));
        } catch (IOException | IllegalArgumentException e) {
            String reason = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            return new AttemptResult(null, reason, millisSince(started));
        }
    }

    private HttpRequest buildRequest(ClaimedDelivery d) {
        String body = json.writeValueAsString(new Body(d.eventId(), d.type(), d.eventCreatedAt(), d.payload()));
        long timestamp = Instant.now().getEpochSecond();
        return HttpRequest.newBuilder(URI.create(d.url()))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("webhook-id", d.eventId().toString()) // the same on every retry, so receivers can spot repeats
                .header("webhook-timestamp", String.valueOf(timestamp))
                .header("webhook-signature", WebhookSigner.sign(d.secret(), timestamp, body))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private static int millisSince(long startedNanos) {
        return (int) Duration.ofNanos(System.nanoTime() - startedNanos).toMillis();
    }
}
