package io.github.samiba10.billing.invoicing.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Nightly: re-rates every period that may bill differently now, each in its own transaction. */
@Component
@ConditionalOnProperty(prefix = "billing.invoicing.scheduler", name = "enabled", matchIfMissing = true)
class RerateJob {

  private static final Logger log = LoggerFactory.getLogger(RerateJob.class);

  private final RerateService rerate;

  RerateJob(RerateService rerate) {
    this.rerate = rerate;
  }

  @Scheduled(cron = "${billing.invoicing.rerate-cron:0 30 2 * * *}", zone = "UTC")
  int rerateAll() {
    int issued = 0;
    for (long id : rerate.periodsNeedingRerate()) {
      try {
        if (rerate.rerate(id).isPresent()) {
          issued++;
        }
      } catch (RuntimeException e) {
        log.error("Could not re-rate billing period {}; retried on the next run", id, e);
      }
    }
    return issued;
  }
}
