package com.shourya.webhooks.event;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Something that happened in the source application. It never changes once saved. */
@Entity
@Table(name = "events")
public class Event {

    @Id
    private UUID id;

    private String idempotencyKey;
    private String type;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json")
    private String payload;

    private Instant createdAt;

    protected Event() {
        // for JPA
    }

    public Event(String idempotencyKey, String type, String payload) {
        this.id = UUID.randomUUID();
        this.idempotencyKey = idempotencyKey;
        this.type = type;
        this.payload = payload;
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public UUID getId() {
        return id;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getType() {
        return type;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
