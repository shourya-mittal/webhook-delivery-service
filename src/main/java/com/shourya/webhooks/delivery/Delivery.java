package com.shourya.webhooks.delivery;

import java.time.Instant;
import java.util.UUID;

import com.shourya.webhooks.endpoint.Endpoint;
import com.shourya.webhooks.event.Event;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/**
 * Lets DeliveryRepository query the deliveries table. It is read-only (@Immutable):
 * every change goes through DeliveryQueue, where the locking rules are.
 */
@Entity
@Immutable
@Table(name = "deliveries")
public class Delivery {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    private Event event;

    @ManyToOne(fetch = FetchType.LAZY)
    private Endpoint endpoint;

    @Enumerated(EnumType.STRING)
    private DeliveryStatus status;

    private int attemptCount;
    private Instant nextAttemptAt;
    private String lastError;
    private Instant createdAt;
    private Instant updatedAt;

    protected Delivery() {
        // for JPA
    }
}
