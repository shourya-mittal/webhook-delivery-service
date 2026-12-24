package com.shourya.webhooks.event;

import java.time.Instant;
import java.util.UUID;

public record EventResponse(UUID id, String type, Instant createdAt, int deliveriesCreated, boolean duplicate) {

    static EventResponse from(EventResult result) {
        Event e = result.event();
        return new EventResponse(
                e.getId(), e.getType(), e.getCreatedAt(), result.deliveriesCreated(), result.duplicate());
    }
}
