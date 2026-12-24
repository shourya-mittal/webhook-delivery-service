package com.shourya.webhooks.endpoint;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What GET /endpoints returns. It leaves the secret out on purpose. */
public record EndpointResponse(
        UUID id, String url, String name, List<String> eventTypes, boolean active, Instant createdAt) {

    static EndpointResponse from(Endpoint e) {
        return new EndpointResponse(
                e.getId(), e.getUrl(), e.getName(), e.getEventTypes(), e.isActive(), e.getCreatedAt());
    }
}
