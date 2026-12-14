package io.github.samiba10.billing.reconciliation.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Nightly, after re-rating (02:30): the full report. */
@Component
@ConditionalOnProperty(prefix = "billing.invoicing.scheduler", name = "enabled", matchIfMissing = true)
class ReconciliationJob {

  private final ReconciliationService service;

  ReconciliationJob(ReconciliationService service) {
    this.service = service;
  }

  @Scheduled(cron = "${billing.reconciliation.cron:0 0 3 * * *}", zone = "UTC")
  void runAll() {
    service.runAll();
  }
}
