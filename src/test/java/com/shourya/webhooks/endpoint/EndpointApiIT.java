package com.shourya.webhooks.endpoint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shourya.webhooks.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@IntegrationTest
class EndpointApiIT {

    private static final String KEY = "Bearer test-api-key";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void registersAReceiverAndReturnsItsSecretOnce() throws Exception {
        register("""
                {"url": "https://example.com/hook", "name": "Orders", "eventTypes": ["order.created", "order.paid"]}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.secret").value(matchesPattern("whsec_[0-9a-f]{48}")));

        mvc.perform(get("/endpoints").header(HttpHeaders.AUTHORIZATION, KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].url").value("https://example.com/hook"))
                .andExpect(jsonPath("$[0].name").value("Orders"))
                .andExpect(jsonPath("$[0].eventTypes").value(contains("order.created", "order.paid")))
                .andExpect(jsonPath("$[0].secret").doesNotExist());
    }

    @Test
    void listsNewestFirst() throws Exception {
        register("{\"url\": \"https://example.com/first\"}");
        register("{\"url\": \"https://example.com/second\"}");

        mvc.perform(get("/endpoints").header(HttpHeaders.AUTHORIZATION, KEY))
                .andExpect(jsonPath("$[*].url")
                        .value(contains("https://example.com/second", "https://example.com/first")));
    }

    @Test
    void nothingIsSavedWithoutTheKey() throws Exception {
        mvc.perform(post("/endpoints").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\": \"https://example.com/hook\"}"))
                .andExpect(status().isUnauthorized());

        assertThat(jdbc.sql("SELECT count(*) FROM endpoints").query(Integer.class).single()).isZero();
    }

    private ResultActions register(String body) throws Exception {
        return mvc.perform(post("/endpoints").header(HttpHeaders.AUTHORIZATION, KEY)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
