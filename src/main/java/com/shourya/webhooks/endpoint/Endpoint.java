package com.shourya.webhooks.endpoint;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A receiver: an application that wants webhooks sent to its URL. */
@Entity
@Table(name = "endpoints")
public class Endpoint {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private String name;
    private String url;
    private String secret;
    private List<String> eventTypes; // a PostgreSQL text[]; empty = receives every type
    private boolean active;
    private Instant createdAt;

    protected Endpoint() {
        // JPA needs a no-argument constructor to build objects from rows.
    }

    public Endpoint(String name, String url, String secret, List<String> eventTypes) {
        this.name = name;
        this.url = url;
        this.secret = secret;
        this.eventTypes = List.copyOf(eventTypes);
        this.active = true;
        // PostgreSQL stores microseconds. Truncating keeps this object equal to its row.
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getUrl() {
        return url;
    }

    public String getSecret() {
        return secret;
    }

    public List<String> getEventTypes() {
        return eventTypes;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
