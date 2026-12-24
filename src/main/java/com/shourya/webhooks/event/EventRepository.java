package com.shourya.webhooks.event;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.NativeQuery;

public interface EventRepository extends JpaRepository<Event, UUID> {

    /**
     * Saves the event unless its idempotency key is already used. Returns 1 if saved, 0 if not.
     *
     * If another request is saving the same key right now, PostgreSQL makes this one wait for it
     * to finish. Checking with a SELECT first would let both requests through.
     */
    @Modifying
    @NativeQuery("""
            INSERT INTO events (id, idempotency_key, type, payload, created_at)
            VALUES (:#{#event.id}, :#{#event.idempotencyKey}, :#{#event.type},
                    CAST(:#{#event.payload} AS json), :#{#event.createdAt})
            ON CONFLICT (idempotency_key) DO NOTHING
            """)
    int insertIfNew(Event event);

    Optional<Event> findByIdempotencyKey(String idempotencyKey);

    /** Fan-out: one PENDING delivery for each active endpoint that wants this type. Returns how many. */
    @Modifying
    @NativeQuery("""
            INSERT INTO deliveries (event_id, endpoint_id)
            SELECT :eventId, e.id
              FROM endpoints e
             WHERE e.active
               AND (cardinality(e.event_types) = 0 OR :type = ANY (e.event_types))
            """)
    int createDeliveries(UUID eventId, String type);
}
