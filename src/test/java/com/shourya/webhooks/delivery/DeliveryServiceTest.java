package com.shourya.webhooks.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.shourya.webhooks.error.ConflictException;
import com.shourya.webhooks.error.NotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DeliveryServiceTest {

    private static final UUID ID = UUID.randomUUID();

    @Mock
    DeliveryRepository deliveries;

    @Mock
    AttemptRepository attempts;

    @Mock
    DeliveryQueue queue;

    @InjectMocks
    DeliveryService service;

    @Test
    void replayReturnsTheRequeuedDelivery() {
        DeliveryResponse requeued = delivery(DeliveryStatus.PENDING);
        when(queue.replay(ID)).thenReturn(true);
        when(deliveries.findResponse(ID)).thenReturn(Optional.of(requeued));

        assertThat(service.replay(ID)).isEqualTo(requeued);
    }

    @Test
    void replayingADeliveryThatIsNotDeadIsAConflict() {
        when(queue.replay(ID)).thenReturn(false);
        when(deliveries.findResponse(ID)).thenReturn(Optional.of(delivery(DeliveryStatus.SUCCEEDED)));

        assertThatThrownBy(() -> service.replay(ID))
                .isInstanceOf(ConflictException.class).hasMessageContaining("SUCCEEDED");
    }

    @Test
    void replayingAnUnknownDeliveryIsNotFound() {
        when(queue.replay(ID)).thenReturn(false);
        when(deliveries.findResponse(ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.replay(ID)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void attemptsOfAnUnknownDeliveryAreNotFound() {
        when(deliveries.existsById(ID)).thenReturn(false);

        assertThatThrownBy(() -> service.attempts(ID)).isInstanceOf(NotFoundException.class);
        verifyNoInteractions(attempts);
    }

    private static DeliveryResponse delivery(DeliveryStatus status) {
        Instant now = Instant.now();
        return new DeliveryResponse(ID, status, UUID.randomUUID(), "order.created", UUID.randomUUID(),
                "https://example.com/hook", 0, now, null, now, now);
    }
}
