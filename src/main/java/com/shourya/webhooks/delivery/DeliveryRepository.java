package com.shourya.webhooks.delivery;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * These queries are JPQL: they name classes and fields, not tables and columns.
 *
 * Each one fills DeliveryResponse directly with a join, for two reasons: loading entities would
 * run extra queries per row for the event and endpoint (the "N+1" problem), and it would also
 * load every payload, which can be 256 KB each.
 */
public interface DeliveryRepository extends Repository<Delivery, UUID> {

    String SELECT = """
            SELECT new com.shourya.webhooks.delivery.DeliveryResponse(
                   d.id, d.status, ev.id, ev.type, ep.id, ep.url,
                   d.attemptCount, d.nextAttemptAt, d.lastError, d.createdAt, d.updatedAt)
              FROM Delivery d JOIN d.event ev JOIN d.endpoint ep
            """;
    String NEWEST_FIRST = " ORDER BY d.createdAt DESC, d.id DESC";

    @Query(value = SELECT + NEWEST_FIRST, countQuery = "SELECT count(d) FROM Delivery d")
    Page<DeliveryResponse> findPage(Pageable page);

    @Query(value = SELECT + " WHERE d.status = :status" + NEWEST_FIRST,
            countQuery = "SELECT count(d) FROM Delivery d WHERE d.status = :status")
    Page<DeliveryResponse> findPageByStatus(DeliveryStatus status, Pageable page);

    @Query(SELECT + " WHERE d.id = :id")
    Optional<DeliveryResponse> findResponse(UUID id);

    boolean existsById(UUID id);
}
