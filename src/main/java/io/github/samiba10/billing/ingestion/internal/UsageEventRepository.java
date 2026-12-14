package io.github.samiba10.billing.ingestion.internal;

import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Append-only store of usage events. Plain SQL: idempotency rests on {@code ON CONFLICT DO NOTHING}. */
@Repository
class UsageEventRepository {

  private final JdbcClient jdbc;

  UsageEventRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Inserts the event unless {@code (customer_id, event_id)} exists. Returns true if this call stored it.
   * Under concurrency, a second writer of the same key waits for the first and then inserts nothing.
   */
  boolean insertIfAbsent(long customerId, String eventId, String meterCode, long quantity, Instant occurredAt,
      Instant receivedAt, String payloadHash) {
    return jdbc.sql("""
            insert into usage_events (customer_id, event_id, meter_code, quantity, occurred_at, received_at, payload_hash)
            values (:customerId, :eventId, :meterCode, :quantity, :occurredAt, :receivedAt, :hash)
            on conflict (customer_id, event_id) do nothing
            returning id""")
        .param("customerId", customerId)
        .param("eventId", eventId)
        .param("meterCode", meterCode)
        .param("quantity", quantity)
        .param("occurredAt", java.sql.Timestamp.from(occurredAt))
        .param("receivedAt", java.sql.Timestamp.from(receivedAt))
        .param("hash", payloadHash)
        .query(Long.class)
        .optional()
        .isPresent();
  }

  Optional<String> storedHash(long customerId, String eventId) {
    return jdbc.sql("select payload_hash from usage_events where customer_id = :customerId and event_id = :eventId")
        .param("customerId", customerId)
        .param("eventId", eventId)
        .query(String.class)
        .optional();
  }
}
