package com.shourya.webhooks.delivery;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/** One HTTP attempt. Read-only here; DeliveryQueue writes the rows. */
@Entity
@Immutable
@Table(name = "attempts")
public class Attempt {

    @Id
    private Long id;

    private UUID deliveryId;
    private Instant attemptedAt;
    private Integer statusCode;
    private String error;
    private int durationMs;

    protected Attempt() {
        // for JPA
    }

    public Instant getAttemptedAt() {
        return attemptedAt;
    }

    public Integer getStatusCode() {
        return statusCode;
    }

    public String getError() {
        return error;
    }

    public int getDurationMs() {
        return durationMs;
    }
}
