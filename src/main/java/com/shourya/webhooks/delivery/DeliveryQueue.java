package com.shourya.webhooks.delivery;

import java.sql.Types;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Uses the deliveries table as a work queue. This is plain SQL through JdbcClient, not JPA,
 * because the locking is the whole point and should be easy to see.
 * Every time comparison uses the database clock, so workers' clocks don't have to agree.
 */
@Repository
public class DeliveryQueue {

    private final JdbcClient jdbc;

    public DeliveryQueue(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Gives up on deliveries whose worker died during the last allowed attempt.
     * Nobody is left to save a result for them, and claimDue won't pick them up again.
     */
    int deadLetterAbandoned(int maxAttempts) {
        return jdbc.sql("""
                UPDATE deliveries
                   SET status = 'DEAD',
                       last_error = 'worker stopped during the last attempt',
                       locked_until = NULL,
                       claim_token = NULL,
                       updated_at = now()
                 WHERE id IN (SELECT id
                                FROM deliveries
                               WHERE status = 'IN_FLIGHT' AND locked_until < now()
                                 AND attempt_count >= :maxAttempts
                                 FOR UPDATE SKIP LOCKED)
                """)
                .param("maxAttempts", maxAttempts)
                .update();
    }

    /**
     * Claims deliveries that are due, or whose worker's lease ran out.
     *
     * FOR UPDATE locks the chosen rows, and SKIP LOCKED makes other workers pass over them
     * instead of waiting. The locks last only for this one statement. After that, status and
     * locked_until (the lease) keep other workers away while the request is sent.
     *
     * Attempts are counted here, not after sending, so a delivery that crashes every worker
     * still runs out of attempts.
     */
    List<ClaimedDelivery> claimDue(int limit, Duration lease, int maxAttempts) {
        return jdbc.sql("""
                WITH due AS (
                    SELECT id
                      FROM deliveries
                     WHERE (status = 'PENDING' AND next_attempt_at <= now())
                        OR (status = 'IN_FLIGHT' AND locked_until < now() AND attempt_count < :maxAttempts)
                     ORDER BY next_attempt_at
                     LIMIT :limit
                       FOR UPDATE SKIP LOCKED
                ), claimed AS (
                    UPDATE deliveries d
                       SET status = 'IN_FLIGHT',
                           attempt_count = d.attempt_count + 1,
                           locked_until = now() + :leaseMs * interval '1 millisecond',
                           claim_token = gen_random_uuid(),
                           updated_at = now()
                      FROM due
                     WHERE d.id = due.id
                    RETURNING d.*
                )
                SELECT c.id, c.claim_token, c.attempt_count, c.event_id,
                       ev.type, ev.payload, ev.created_at, ep.url, ep.secret
                  FROM claimed c
                  JOIN events ev ON ev.id = c.event_id
                  JOIN endpoints ep ON ep.id = c.endpoint_id
                """)
                .param("limit", limit)
                .param("leaseMs", lease.toMillis())
                .param("maxAttempts", maxAttempts)
                .query((row, n) -> new ClaimedDelivery(
                        row.getObject("id", UUID.class),
                        row.getObject("claim_token", UUID.class),
                        row.getInt("attempt_count"),
                        row.getObject("event_id", UUID.class),
                        row.getString("type"),
                        row.getString("payload"),
                        row.getObject("created_at", OffsetDateTime.class).toInstant(),
                        row.getString("url"),
                        row.getString("secret")))
                .list();
    }

    /**
     * Logs the attempt and moves the delivery to its next status. Returns false if this worker no longer owns it.
     *
     * If our lease ran out and another worker claimed the delivery, its claim_token has changed,
     * so the UPDATE matches nothing and our late result can't overwrite the newer claim.
     * The attempt is still logged, because the request really was sent.
     */
    @Transactional
    boolean saveResult(ClaimedDelivery delivery, AttemptResult result, DeliveryStatus next, Duration delay) {
        jdbc.sql("""
                INSERT INTO attempts (delivery_id, attempted_at, status_code, error, duration_ms)
                VALUES (:id, now() - :durationMs * interval '1 millisecond', :statusCode, :error, :durationMs)
                """)
                .param("id", delivery.id())
                .param("statusCode", result.statusCode(), Types.INTEGER)
                .param("error", result.error(), Types.VARCHAR)
                .param("durationMs", result.durationMs())
                .update();

        int updated = jdbc.sql("""
                UPDATE deliveries
                   SET status = :status,
                       next_attempt_at = now() + :delayMs * interval '1 millisecond',
                       last_error = :error,
                       locked_until = NULL,
                       claim_token = NULL,
                       updated_at = now()
                 WHERE id = :id AND claim_token = :claimToken
                """)
                .param("status", next.name())
                .param("delayMs", delay.toMillis())
                .param("error", result.error(), Types.VARCHAR)
                .param("id", delivery.id())
                .param("claimToken", delivery.claimToken())
                .update();
        return updated == 1;
    }

    /**
     * Puts a dead delivery back in the queue. Returns false if it isn't dead or doesn't exist.
     *
     * The check and the change are one statement, so two replays at once can't both succeed.
     */
    boolean replay(UUID deliveryId) {
        return jdbc.sql("""
                UPDATE deliveries
                   SET status = 'PENDING',
                       attempt_count = 0,
                       next_attempt_at = now(),
                       last_error = NULL,
                       updated_at = now()
                 WHERE id = :id AND status = 'DEAD'
                """)
                .param("id", deliveryId)
                .update() == 1;
    }
}
