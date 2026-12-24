package com.shourya.webhooks.endpoint;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The only response that includes the signing secret. The caller must save it. */
public record CreatedEndpointResponse(
        UUID id, String url, String name, List<String> eventTypes, boolean active, Instant createdAt, String secret) {

    static CreatedEndpointResponse from(Endpoint e) {
        return new CreatedEndpointResponse(
                e.getId(), e.getUrl(), e.getName(), e.getEventTypes(), e.isActive(), e.getCreatedAt(), e.getSecret());
    }
}
