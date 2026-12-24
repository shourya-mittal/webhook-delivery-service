package com.shourya.webhooks.delivery;

import java.time.Instant;
import java.util.UUID;

/** attemptCount restarts at 0 after a replay. nextAttemptAt is null unless the delivery is PENDING. */
public record DeliveryResponse(
        UUID id,
        DeliveryStatus status,
        UUID eventId,
        String eventType,
        UUID endpointId,
        String endpointUrl,
        int attemptCount,
        Instant nextAttemptAt,
        String lastError,
        Instant createdAt,
        Instant updatedAt) {

    public DeliveryResponse {
        if (status != DeliveryStatus.PENDING) {
            nextAttemptAt = null; // the column keeps an old time that would only confuse callers
        }
    }
}
