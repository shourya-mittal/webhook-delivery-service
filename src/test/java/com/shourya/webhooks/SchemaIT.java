package com.shourya.webhooks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

/** The database itself must reject bad data, whatever the Java code does. */
@IntegrationTest
@Transactional // each test is rolled back
class SchemaIT {

    @Autowired
    JdbcClient jdbc;

    @Test
    void flywayCreatesTheTables() {
        var tables = jdbc.sql("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'")
                .query(String.class).list();

        assertThat(tables).contains("endpoints", "events", "deliveries", "attempts");
    }

    @Test
    void sameIdempotencyKeyIsRejected() {
        insertEvent("order-1");

        assertThatThrownBy(() -> insertEvent("order-1")).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void eventsWithoutAnIdempotencyKeyDoNotConflict() {
        insertEvent(null);
        insertEvent(null);

        assertThat(jdbc.sql("SELECT count(*) FROM events WHERE idempotency_key IS NULL")
                .query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void unknownDeliveryStatusIsRejected() {
        insertEvent("order-2");
        jdbc.sql("INSERT INTO endpoints (url, secret) VALUES ('http://localhost/hook', 'test')").update();

        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO deliveries (event_id, endpoint_id, status)
                SELECT ev.id, ep.id, 'LOST' FROM events ev CROSS JOIN endpoints ep
                """).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("deliveries_status_check");
    }

    private void insertEvent(String key) {
        jdbc.sql("INSERT INTO events (idempotency_key, type, payload) VALUES (:key, 'order.created', '{}')")
                .param("key", key, java.sql.Types.VARCHAR)
                .update();
    }
}
