package com.shourya.webhooks.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.shourya.webhooks.IntegrationTest;
import com.shourya.webhooks.endpoint.Endpoint;
import com.shourya.webhooks.endpoint.EndpointRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

@IntegrationTest
class EventApiIT {

    private static final String ORDER = "{\"type\": \"order.created\", \"payload\": {\"orderId\": 1}}";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EndpointRepository endpoints;

    @Autowired
    EventService service;

    @Test
    void createsOnePendingDeliveryForEachInterestedEndpoint() throws Exception {
        endpoint("https://all.example.com");
        endpoint("https://orders.example.com", "order.created", "order.paid");
        endpoint("https://users.example.com", "user.created");
        endpoint("https://paused.example.com");
        jdbc.sql("UPDATE endpoints SET active = false WHERE url LIKE '%paused%'").update();

        send("key-1", ORDER)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.deliveriesCreated").value(2))
                .andExpect(jsonPath("$.duplicate").value(false));

        assertThat(jdbc.sql("""
                SELECT e.url FROM deliveries d JOIN endpoints e ON e.id = d.endpoint_id
                 WHERE d.status = 'PENDING' AND d.attempt_count = 0
                """).query(String.class).list())
                .containsExactlyInAnyOrder("https://all.example.com", "https://orders.example.com");
    }

    @Test
    void aRepeatedKeyReturnsTheOriginalEvent() throws Exception {
        endpoint("https://example.com");
        String first = send("key-1", ORDER).andReturn().getResponse().getContentAsString();
        String originalId = JsonMapper.shared().readTree(first).get("id").asString();

        send("key-1", ORDER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(originalId))
                .andExpect(jsonPath("$.duplicate").value(true))
                .andExpect(jsonPath("$.deliveriesCreated").value(0));

        assertThat(count("events")).isEqualTo(1);
        assertThat(count("deliveries")).isEqualTo(1);
    }

    @Test
    void simultaneousRepeatsCreateOneEvent() throws Exception {
        endpoint("https://example.com");
        int callers = 8;
        var request = new CreateEventRequest("order.created", JsonMapper.shared().readTree("{}"));
        var start = new CountDownLatch(1);
        List<EventResult> results = new ArrayList<>();

        try (var threads = Executors.newFixedThreadPool(callers)) {
            List<Future<EventResult>> futures = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                futures.add(threads.submit(() -> {
                    start.await(); // hold every thread here, then release them together
                    return service.ingest("same-key", request);
                }));
            }
            start.countDown();
            for (var future : futures) {
                results.add(future.get());
            }
        }

        assertThat(results).filteredOn(r -> !r.duplicate()).hasSize(1);
        assertThat(results).extracting(r -> r.event().getId()).containsOnly(results.getFirst().event().getId());
        assertThat(count("events")).isEqualTo(1);
        assertThat(count("deliveries")).isEqualTo(1);
    }

    @Test
    void withoutAKeyEveryRequestIsANewEvent() throws Exception {
        send(null, ORDER).andExpect(status().isAccepted());
        send(null, ORDER).andExpect(status().isAccepted());

        assertThat(count("events")).isEqualTo(2);
    }

    @Test
    void ifCreatingDeliveriesFailsTheEventIsNotSavedEither() throws Exception {
        endpoint("https://example.com");
        jdbc.sql("ALTER TABLE deliveries ADD CONSTRAINT always_fails CHECK (false)").update();
        try {
            send("key-1", ORDER).andExpect(status().isInternalServerError());
        } finally {
            jdbc.sql("ALTER TABLE deliveries DROP CONSTRAINT always_fails").update();
        }
        assertThat(count("events")).isZero();

        // The failed attempt didn't use up the key, so the sender can safely retry.
        send("key-1", ORDER).andExpect(status().isAccepted());
    }

    @Test
    void thePayloadIsStoredExactly() throws Exception {
        String payload = "{\"z\":1,\"a\":12345678901234567890.10,\"huge\":1E+400000,\"text\":\"a\\u0000b ₹\"}";

        send("key-1", "{\"type\": \"order.created\", \"payload\": " + payload + "}").andExpect(status().isAccepted());

        assertThat(jdbc.sql("SELECT payload::text FROM events").query(String.class).single()).isEqualTo(payload);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            key-1   | {"payload": {}}                              | type
            key-1   | {"type": "has spaces", "payload": {}}        | type
            key-1   | {"type": "order.created"}                    | payload
            two key | {"type": "order.created", "payload": {}}     | idempotencyKey
            ''      | {"type": "order.created", "payload": {}}     | idempotencyKey
            """)
    void invalidRequestsAreA400(String key, String body, String field) throws Exception {
        send(key, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors." + field).isNotEmpty());
        assertThat(count("events")).isZero();
    }

    @Test
    void oversizedBodiesAreA413() throws Exception {
        String big = "x".repeat(300_000);

        send("key-1", "{\"type\": \"order.created\", \"payload\": \"" + big + "\"}")
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.status").value(413));
        assertThat(count("events")).isZero();
    }

    @Test
    void theApiKeyIsRequired() throws Exception {
        mvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON).content(ORDER))
                .andExpect(status().isUnauthorized());
        assertThat(count("events")).isZero();
    }

    private UUID endpoint(String url, String... eventTypes) {
        return endpoints.save(new Endpoint(null, url, "test-secret", List.of(eventTypes))).getId();
    }

    private ResultActions send(String key, String body) throws Exception {
        var request = post("/events").header(HttpHeaders.AUTHORIZATION, "Bearer test-api-key")
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mvc.perform(request);
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }
}
