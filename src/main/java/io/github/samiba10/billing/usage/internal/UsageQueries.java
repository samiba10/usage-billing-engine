package io.github.samiba10.billing.usage.internal;

import io.github.samiba10.billing.catalog.Aggregation;
import io.github.samiba10.billing.catalog.CatalogApi;
import io.github.samiba10.billing.usage.UsageApi;
import io.github.samiba10.billing.usage.UsageEventView;
import io.github.samiba10.billing.usage.UsageTotals;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Aggregation SQL over {@code usage_events} (written by ingestion, read-only here). One grouped query returns both
 * SUM and MAX per meter; the meter's aggregation picks which one counts. Served by the index
 * {@code (customer_id, meter_code, occurred_at)}.
 */
@Service
class UsageQueries implements UsageApi {

  /** PostgreSQL "numeric value out of range". */
  private static final String OUT_OF_RANGE = "22003";

  private final JdbcClient jdbc;
  private final CatalogApi catalog;

  UsageQueries(JdbcClient jdbc, CatalogApi catalog) {
    this.jdbc = jdbc;
    this.catalog = catalog;
  }

  private record MeterRow(String meterCode, long sum, long max, long count) {}

  @Override
  public UsageTotals totals(long customerId, Instant from, Instant to) {
    checkRange(from, to);
    try {
      var rows = jdbc.sql("""
              select meter_code, sum(quantity)::bigint as sum, max(quantity) as max, count(*) as count
              from usage_events
              where customer_id = :customerId and occurred_at >= :from and occurred_at < :to
              group by meter_code""")
          .param("customerId", customerId)
          .param("from", Timestamp.from(from))
          .param("to", Timestamp.from(to))
          .query((rs, n) -> new MeterRow(rs.getString("meter_code"), rs.getLong("sum"), rs.getLong("max"), rs.getLong("count")))
          .list();
      Map<String, Long> byMeter = new HashMap<>();
      long events = 0;
      for (MeterRow row : rows) {
        boolean max = catalog.meter(row.meterCode()).aggregation() == Aggregation.MAX;
        byMeter.put(row.meterCode(), max ? row.max() : row.sum());
        events += row.count();
      }
      return new UsageTotals(byMeter, events);
    } catch (DataAccessException e) {
      if (e.getMostSpecificCause() instanceof SQLException sql && OUT_OF_RANGE.equals(sql.getSQLState())) {
        throw new ArithmeticException("usage total exceeds 64 bits for customer " + customerId);
      }
      throw e;
    }
  }

  @Override
  public long receivedAfter(long customerId, Instant from, Instant to, Instant receivedAfter) {
    checkRange(from, to);
    return jdbc.sql("""
            select count(*) from usage_events
            where customer_id = :customerId and occurred_at >= :from and occurred_at < :to
              and received_at > :receivedAfter""")
        .param("customerId", customerId)
        .param("from", Timestamp.from(from))
        .param("to", Timestamp.from(to))
        .param("receivedAfter", Timestamp.from(receivedAfter))
        .query(Long.class)
        .single();
  }

  @Override
  public Set<String> meterCodes(long customerId, Instant from, Instant to) {
    checkRange(from, to);
    return new HashSet<>(jdbc.sql("""
            select distinct meter_code from usage_events
            where customer_id = :customerId and occurred_at >= :from and occurred_at < :to""")
        .param("customerId", customerId)
        .param("from", Timestamp.from(from))
        .param("to", Timestamp.from(to))
        .query(String.class)
        .list());
  }

  @Override
  public List<UsageEventView> events(long customerId, String eventIdPrefix, int limit) {
    // starts_with, not LIKE: '%' and '_' in an event id are matched literally
    return jdbc.sql("""
            select event_id, meter_code, quantity, occurred_at, received_at, duplicate_count
            from usage_events
            where customer_id = :customerId and starts_with(event_id, :prefix)
            order by occurred_at desc, id desc
            limit :limit""")
        .param("customerId", customerId)
        .param("prefix", eventIdPrefix)
        .param("limit", limit)
        .query((rs, n) -> new UsageEventView(rs.getString("event_id"), rs.getString("meter_code"),
            rs.getLong("quantity"), rs.getTimestamp("occurred_at").toInstant(),
            rs.getTimestamp("received_at").toInstant(), rs.getInt("duplicate_count")))
        .list();
  }

  private static void checkRange(Instant from, Instant to) {
    if (from.isAfter(to)) {
      throw new IllegalArgumentException("range runs backwards: " + from + " .. " + to);
    }
  }
}
