package io.github.samiba10.billing.reconciliation.internal;

import io.github.samiba10.billing.invoicing.InvoicingApi;
import io.github.samiba10.billing.reconciliation.ReconStatus;
import io.github.samiba10.billing.reconciliation.ReconciliationApi;
import io.github.samiba10.billing.reconciliation.ReconciliationRow;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ReconciliationService implements ReconciliationApi {

  private final Reconciler reconciler;
  private final ReconciliationRepository runs;
  private final InvoicingApi invoicing;
  private final Clock clock;

  ReconciliationService(Reconciler reconciler, ReconciliationRepository runs, InvoicingApi invoicing, Clock clock) {
    this.reconciler = reconciler;
    this.runs = runs;
    this.invoicing = invoicing;
    this.clock = clock;
  }

  @Override
  @Transactional
  public List<ReconciliationRow> run(long periodId) {
    var rows = reconciler.reconcile(periodId);
    runs.save(clock.instant(), periodId, rows);
    return rows;
  }

  @Override
  @Transactional
  public List<ReconciliationRow> runAll() {
    var rows = new ArrayList<ReconciliationRow>();
    for (long periodId : invoicing.invoicedPeriodIds()) {
      rows.addAll(reconciler.reconcile(periodId));
    }
    runs.save(clock.instant(), null, rows);
    return rows;
  }

  @Transactional(readOnly = true)
  List<ReconciliationRow> latest(ReconStatus status) {
    return runs.latestFullRun(status);
  }
}
