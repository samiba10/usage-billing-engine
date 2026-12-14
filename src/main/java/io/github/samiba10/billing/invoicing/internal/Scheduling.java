package io.github.samiba10.billing.invoicing.internal;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Runs the close job every {@code billing.invoicing.close-interval}. Off with {@code billing.invoicing.scheduler.enabled=false}. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "billing.invoicing.scheduler", name = "enabled", matchIfMissing = true)
class Scheduling {

  private final PeriodCloser closer;
  private final Clock clock;

  Scheduling(PeriodCloser closer, Clock clock) {
    this.closer = closer;
    this.clock = clock;
  }

  @Scheduled(fixedDelayString = "${billing.invoicing.close-interval:PT1M}")
  void closeDuePeriods() {
    closer.closeDue(clock.instant());
  }
}
