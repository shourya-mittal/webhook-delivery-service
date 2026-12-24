package com.shourya.webhooks.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class EventServiceTest {

    @Mock
    EventRepository repository;

    @InjectMocks
    EventService service;

    private final CreateEventRequest request =
            new CreateEventRequest("order.created", JsonMapper.shared().readTree("{\"orderId\": 1}"));

    @Test
    void aNewEventGetsDeliveries() {
        when(repository.insertIfNew(any())).thenReturn(1);
        when(repository.createDeliveries(any(), any())).thenReturn(3);

        EventResult result = service.ingest("key-1", request);

        assertThat(result.duplicate()).isFalse();
        assertThat(result.deliveriesCreated()).isEqualTo(3);
        verify(repository).createDeliveries(result.event().getId(), "order.created");
    }

    @Test
    void aDuplicateReturnsTheOriginalAndCreatesNothing() {
        Event original = new Event("key-1", "order.created", "{}");
        when(repository.insertIfNew(any())).thenReturn(0);
        when(repository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(original));

        EventResult result = service.ingest("key-1", request);

        assertThat(result).isEqualTo(new EventResult(original, 0, true));
        verify(repository, never()).createDeliveries(any(), any());
    }
}
