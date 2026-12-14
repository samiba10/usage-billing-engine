package io.github.samiba10.billing.invoicing.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Nightly: re-rates every period that may bill differently now, each in its own transaction. */
@Component
@ConditionalOnProperty(prefix = "billing.invoicing.scheduler", name = "enabled", matchIfMissing = true)
class RerateJob {

  private final InvoicingService invoicing;

  RerateJob(InvoicingService invoicing) {
    this.invoicing = invoicing;
  }

  @Scheduled(cron = "${billing.invoicing.rerate-cron:0 30 2 * * *}", zone = "UTC")
  int rerateAll() {
    return invoicing.rerateDue();
  }
}
