package com.shourya.webhooks.endpoint;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shourya.webhooks.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Starts only the web layer: controller, validation, error handler and security. The service is a mock. */
@WebMvcTest(EndpointController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class EndpointControllerTest {

    private static final String KEY = "Bearer test-api-key";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    EndpointService service;

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            {}                                                               | url
            {"url": "not-a-url"}                                             | url
            {"url": "https://example.com", "secret": "short"}                | secret
            {"url": "https://example.com", "name": "a\\u0000b"}              | name
            {"url": "https://example.com", "eventTypes": ["ok", "not ok"]}   | eventTypes[1]
            {"url": "https://example.com", "eventTypes": [null]}             | eventTypes[0]
            """)
    void invalidFieldsAreNamedInA400(String body, String field) throws Exception {
        postJson(body)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors['" + field + "']").isNotEmpty());
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{not json", "[]", "{\"url\": {\"a\": 1}}"})
    void unreadableBodiesAreA400(String body) throws Exception {
        postJson(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("request body")));
    }

    @Test
    void misspelledFieldsAreRejectedByName() throws Exception {
        postJson("{\"url\": \"https://example.com\", \"eventType\": [\"order.created\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Unknown field: eventType"));
        verifyNoInteractions(service);
    }

    @Test
    void unexpectedErrorsDoNotLeakDetails() throws Exception {
        when(service.create(any())).thenThrow(new IllegalStateException("password=hunter2"));

        postJson("{\"url\": \"https://example.com\"}")
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().string(not(containsString("hunter2"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bearer wrong-key", "Bearer ", "test-api-key", "Basic test-api-key"})
    void wrongKeysAreA401(String authorization) throws Exception {
        mvc.perform(get("/endpoints").header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void aMissingKeyIsA401InTheSameErrorFormat() throws Exception {
        mvc.perform(get("/endpoints"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("A valid API key is required."));
    }

    @Test
    void unknownPathsAndMethodsUseTheSameErrorFormat() throws Exception {
        mvc.perform(get("/nope").header(HttpHeaders.AUTHORIZATION, KEY))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(delete("/endpoints").header(HttpHeaders.AUTHORIZATION, KEY))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    private ResultActions postJson(String body) throws Exception {
        return mvc.perform(post("/endpoints").header(HttpHeaders.AUTHORIZATION, KEY)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
