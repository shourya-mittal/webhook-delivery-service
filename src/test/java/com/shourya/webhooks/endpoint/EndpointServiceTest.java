package com.shourya.webhooks.endpoint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** A unit test: the repository is a Mockito mock, so no Spring and no database. */
@ExtendWith(MockitoExtension.class)
class EndpointServiceTest {

    @Mock
    EndpointRepository repository;

    @InjectMocks
    EndpointService service;

    @BeforeEach
    void saveReturnsItsArgument() {
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void generatesADifferentSecretForEachEndpoint() {
        String first = service.create(request(null, null)).getSecret();
        String second = service.create(request(null, null)).getSecret();

        assertThat(first).matches("whsec_[0-9a-f]{48}");
        assertThat(second).matches("whsec_[0-9a-f]{48}").isNotEqualTo(first);
    }

    @Test
    void keepsTheCallersSecret() {
        assertThat(service.create(request(null, "my-own-secret-123")).getSecret()).isEqualTo("my-own-secret-123");
    }

    @Test
    void noEventTypesMeansAllOfThem() {
        assertThat(service.create(request(null, null)).getEventTypes()).isEmpty();
    }

    private CreateEndpointRequest request(List<String> eventTypes, String secret) {
        return new CreateEndpointRequest("https://example.com/hook", "Orders", eventTypes, secret);
    }
}
