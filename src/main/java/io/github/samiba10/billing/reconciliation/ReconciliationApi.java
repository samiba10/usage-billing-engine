package io.github.samiba10.billing.reconciliation;

import java.util.List;

/** Proves usage = invoiced, per invoiced period and meter. Every run is stored with its time. */
public interface ReconciliationApi {

  /**
   * Reconciles one INVOICED period.
   *
   * @throws io.github.samiba10.billing.shared.DomainException 404 {@code period_not_found},
   *     409 {@code period_not_invoiced}
   */
  List<ReconciliationRow> run(long periodId);

  /** Reconciles every INVOICED period. */
  List<ReconciliationRow> runAll();
}
