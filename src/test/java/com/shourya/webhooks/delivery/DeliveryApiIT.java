package com.shourya.webhooks.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import com.shourya.webhooks.IntegrationTest;
import com.shourya.webhooks.endpoint.Endpoint;
import com.shourya.webhooks.endpoint.EndpointRepository;
import com.shourya.webhooks.event.CreateEventRequest;
import com.shourya.webhooks.event.EventService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

@IntegrationTest
class DeliveryApiIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EndpointRepository endpoints;

    @Autowired
    EventService events;

    @Autowired
    DeliveryWorker worker;

    @Test
    void pagesThroughDeliveriesWithoutGapsOrRepeats() throws Exception {
        endpoint("http://127.0.0.1/a");
        endpoint("http://127.0.0.1/b"); // two deliveries per event, with the same created_at
        for (int i = 0; i < 5; i++) {
            submitEvent();
        }

        List<String> seen = new ArrayList<>();
        for (int page = 0; page < 4; page++) {
            String json = call(get("/deliveries?size=3&page=" + page))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalItems").value(10))
                    .andExpect(jsonPath("$.totalPages").value(4))
                    .andReturn().getResponse().getContentAsString();
            JsonMapper.shared().readTree(json).get("items").forEach(item -> seen.add(item.get("id").asString()));
        }

        List<String> newestFirst = jdbc.sql("SELECT id::text FROM deliveries ORDER BY created_at DESC, id DESC")
                .query(String.class).list();
        assertThat(seen).hasSize(10).isEqualTo(newestFirst);
    }

    @Test
    void filtersByStatus() throws Exception {
        endpoint("http://127.0.0.1/a");
        for (int i = 0; i < 3; i++) {
            submitEvent();
        }
        jdbc.sql("UPDATE deliveries SET status = 'DEAD', last_error = 'HTTP 500' WHERE id = :id")
                .param("id", anyDelivery()).update();

        call(get("/deliveries?status=DEAD"))
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].status").value("DEAD"))
                .andExpect(jsonPath("$.items[0].lastError").value("HTTP 500"))
                .andExpect(jsonPath("$.items[0].eventType").value("order.created"))
                .andExpect(jsonPath("$.items[0].endpointUrl").value("http://127.0.0.1/a"))
                .andExpect(jsonPath("$.items[0].nextAttemptAt").isEmpty());
        call(get("/deliveries?status=PENDING"))
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.items[*].status").value(everyItem(is("PENDING"))))
                .andExpect(jsonPath("$.items[0].nextAttemptAt").isNotEmpty());
        call(get("/deliveries?status=SUCCEEDED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void aDeadDeliveryCanBeReplayedAndKeepsItsWholeHistory() throws Exception {
        UUID id;
        try (var broken = TestReceiver.replying(500)) {
            endpoint(broken.url());
            submitEvent();
            id = anyDelivery();
            for (int i = 0; i < 3; i++) { // max-attempts is 3 in the tests
                jdbc.sql("UPDATE deliveries SET next_attempt_at = now()").update();
                worker.processBatch();
            }
        }
        call(get("/deliveries?status=DEAD")).andExpect(jsonPath("$.items[0].id").value(id.toString()));

        try (var fixed = TestReceiver.replying(200)) {
            jdbc.sql("UPDATE endpoints SET url = :url").param("url", fixed.url()).update();

            call(post("/deliveries/" + id + "/replay"))
                    .andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.attemptCount").value(0))
                    .andExpect(jsonPath("$.lastError").isEmpty());
            worker.processBatch();
        }

        call(get("/deliveries?status=SUCCEEDED")).andExpect(jsonPath("$.items[0].id").value(id.toString()));
        call(get("/deliveries/" + id + "/attempts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].statusCode").value(contains(500, 500, 500, 200)))
                .andExpect(jsonPath("$[0].error").value("HTTP 500"))
                .andExpect(jsonPath("$[3].error").isEmpty())
                .andExpect(jsonPath("$[3].attemptedAt").isNotEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "IN_FLIGHT", "SUCCEEDED"})
    void onlyDeadDeliveriesCanBeReplayed(String current) throws Exception {
        endpoint("http://127.0.0.1/a");
        submitEvent();
        UUID id = anyDelivery();
        jdbc.sql("UPDATE deliveries SET status = :status, attempt_count = 2").param("status", current).update();

        call(post("/deliveries/" + id + "/replay"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString(current)));

        assertThat(jdbc.sql("SELECT status || attempt_count FROM deliveries").query(String.class).single())
                .as("unchanged").isEqualTo(current + "2");
    }

    @Test
    void ofManyReplaysAtOnceOnlyOneSucceeds() throws Exception {
        endpoint("http://127.0.0.1/a");
        submitEvent();
        UUID id = anyDelivery();
        jdbc.sql("UPDATE deliveries SET status = 'DEAD'").update();
        Callable<Integer> replay = () -> call(post("/deliveries/" + id + "/replay"))
                .andReturn().getResponse().getStatus();

        List<Integer> statuses = new ArrayList<>();
        try (var threads = Executors.newFixedThreadPool(5)) {
            for (var future : threads.invokeAll(List.of(replay, replay, replay, replay, replay))) {
                statuses.add(future.get());
            }
        }

        assertThat(statuses).containsExactlyInAnyOrder(202, 409, 409, 409, 409);
    }

    @Test
    void unknownDeliveriesAreA404() throws Exception {
        UUID unknown = UUID.randomUUID();

        call(get("/deliveries/" + unknown + "/attempts"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value(containsString(unknown.toString())));
        call(post("/deliveries/" + unknown + "/replay")).andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @CsvSource({
            "/deliveries?status=LOST", "/deliveries?page=-1", "/deliveries?page=2000000000", "/deliveries?size=0",
            "/deliveries?size=101", "/deliveries?size=abc", "/deliveries/not-a-uuid/attempts"})
    void badParametersAreA400(String url) throws Exception {
        call(get(url)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void theApiKeyIsRequired() throws Exception {
        mvc.perform(get("/deliveries")).andExpect(status().isUnauthorized());
        mvc.perform(post("/deliveries/" + UUID.randomUUID() + "/replay")).andExpect(status().isUnauthorized());
    }

    private ResultActions call(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer test-api-key"));
    }

    private void endpoint(String url) {
        endpoints.save(new Endpoint(null, url, "test-secret", List.of()));
    }

    private void submitEvent() {
        events.ingest(null, new CreateEventRequest("order.created", JsonMapper.shared().readTree("{}")));
    }

    private UUID anyDelivery() {
        return jdbc.sql("SELECT id FROM deliveries LIMIT 1").query(UUID.class).single();
    }
}
