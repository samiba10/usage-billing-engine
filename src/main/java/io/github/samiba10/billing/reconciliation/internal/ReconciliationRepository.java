package io.github.samiba10.billing.reconciliation.internal;

import io.github.samiba10.billing.reconciliation.ReconStatus;
import io.github.samiba10.billing.reconciliation.ReconciliationRow;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ReconciliationRepository {

  private final JdbcClient jdbc;

  ReconciliationRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Stores a run ({@code periodId} null = all invoiced periods) and its rows. */
  void save(Instant at, Long periodId, List<ReconciliationRow> rows) {
    long runId = jdbc.sql("insert into reconciliation_runs (run_at, period_id) values (:at, :period) returning id")
        .param("at", Timestamp.from(at)).param("period", periodId).query(Long.class).single();
    for (var row : rows) {
      jdbc.sql("""
              insert into reconciliation_rows (run_id, period_id, customer_id, meter_code, raw_quantity,
                                               billed_quantity, diff, status)
              values (:run, :period, :customer, :meter, :raw, :billed, :diff, :status)""")
          .param("run", runId).param("period", row.periodId()).param("customer", row.customerId())
          .param("meter", row.meterCode()).param("raw", row.rawQuantity()).param("billed", row.billedQuantity())
          .param("diff", row.diff()).param("status", row.status().name())
          .update();
    }
  }

  /** Rows of the latest full run, optionally only one status; empty before the first run. */
  List<ReconciliationRow> latestFullRun(ReconStatus status) {
    return jdbc.sql("""
            select period_id, customer_id, meter_code, raw_quantity, billed_quantity, diff, status
            from reconciliation_rows
            where run_id = (select id from reconciliation_runs where period_id is null
                            order by run_at desc, id desc limit 1)
              and (cast(:status as varchar) is null or status = :status)
            order by id""")
        .param("status", status == null ? null : status.name())
        .query((rs, n) -> new ReconciliationRow(rs.getLong("period_id"), rs.getLong("customer_id"),
            rs.getString("meter_code"), rs.getLong("raw_quantity"), rs.getLong("billed_quantity"), rs.getLong("diff"),
            ReconStatus.valueOf(rs.getString("status"))))
        .list();
  }
}
