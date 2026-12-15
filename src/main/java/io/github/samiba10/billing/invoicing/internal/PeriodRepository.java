package io.github.samiba10.billing.invoicing.internal;

import io.github.samiba10.billing.invoicing.PeriodRef;
import io.github.samiba10.billing.invoicing.PeriodState;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Billing periods, through plain SQL: the row lock in {@link #lockById} is the point of this class. */
@Repository
class PeriodRepository {

  private static final String COLUMNS =
      "id, subscription_id, customer_id, period_from, period_to, state, finalized_at";

  private final JdbcClient jdbc;

  PeriodRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Opens {@code [from, to)}; a period that already starts at {@code from} is left as it is. */
  void insertOpen(long subscriptionId, long customerId, Instant from, Instant to) {
    jdbc.sql("""
            insert into billing_periods (subscription_id, customer_id, period_from, period_to, state)
            values (:sub, :customer, :from, :to, 'OPEN')
            on conflict (subscription_id, period_from) do nothing""")
        .param("sub", subscriptionId).param("customer", customerId)
        .param("from", ts(from)).param("to", ts(to))
        .update();
  }

  /** {@code SELECT ... FOR UPDATE}: a second finalizer waits here, then sees the period INVOICED. */
  Optional<PeriodRef> lockById(long id) {
    return jdbc.sql("select " + COLUMNS + " from billing_periods where id = :id for update")
        .param("id", id).query(PeriodRepository::map).optional();
  }

  Optional<PeriodRef> findById(long id) {
    return jdbc.sql("select " + COLUMNS + " from billing_periods where id = :id")
        .param("id", id).query(PeriodRepository::map).optional();
  }

  Optional<PeriodRef> openOf(long subscriptionId) {
    return jdbc.sql("select " + COLUMNS + " from billing_periods where subscription_id = :sub and state = 'OPEN'")
        .param("sub", subscriptionId).query(PeriodRepository::map).optional();
  }

  Optional<PeriodRef> containing(long subscriptionId, Instant at) {
    return jdbc.sql("select " + COLUMNS + """
             from billing_periods
            where subscription_id = :sub and period_from <= :at and period_to > :at""")
        .param("sub", subscriptionId).param("at", ts(at)).query(PeriodRepository::map).optional();
  }

  /** The customer's open period that started last. */
  Optional<PeriodRef> latestOpenOfCustomer(long customerId) {
    return jdbc.sql("select " + COLUMNS + """
             from billing_periods where customer_id = :customer and state = 'OPEN'
            order by period_from desc, id desc limit 1""")
        .param("customer", customerId).query(PeriodRepository::map).optional();
  }

  /** The customer's periods, newest first. */
  List<PeriodRef> ofCustomer(long customerId) {
    return jdbc.sql("select " + COLUMNS + " from billing_periods where customer_id = :customer"
            + " order by period_from desc, id desc")
        .param("customer", customerId).query(PeriodRepository::map).list();
  }

  /** OPEN periods that ended at or before {@code endedBy}, oldest first. */
  List<Long> openEndedBy(Instant endedBy) {
    return jdbc.sql("select id from billing_periods where state = 'OPEN' and period_to <= :t order by period_to, id")
        .param("t", ts(endedBy)).query(Long.class).list();
  }

  List<Long> invoicedIds() {
    return jdbc.sql("select id from billing_periods where state = 'INVOICED' order by id").query(Long.class).list();
  }

  void markInvoiced(long id, Instant at) {
    jdbc.sql("update billing_periods set state = 'INVOICED', finalized_at = :at where id = :id and state = 'OPEN'")
        .param("at", ts(at)).param("id", id).update();
  }

  void endOpenAt(long id, Instant to) {
    jdbc.sql("update billing_periods set period_to = :to where id = :id and state = 'OPEN'")
        .param("to", ts(to)).param("id", id).update();
  }

  void deleteOpen(long id) {
    jdbc.sql("delete from billing_periods where id = :id and state = 'OPEN'").param("id", id).update();
  }

  private static PeriodRef map(ResultSet rs, int row) throws SQLException {
    Timestamp finalized = rs.getTimestamp("finalized_at");
    return new PeriodRef(rs.getLong("id"), rs.getLong("subscription_id"), rs.getLong("customer_id"),
        rs.getTimestamp("period_from").toInstant(), rs.getTimestamp("period_to").toInstant(),
        PeriodState.valueOf(rs.getString("state")), finalized == null ? null : finalized.toInstant());
  }

  static Timestamp ts(Instant instant) {
    return Timestamp.from(instant);
  }
}
