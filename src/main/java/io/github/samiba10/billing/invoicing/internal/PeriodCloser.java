package io.github.samiba10.billing.invoicing.internal;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Finalizes every due period, each in its own transaction, so one failing period does not hold back the rest. */
@Component
class PeriodCloser {

  private static final Logger log = LoggerFactory.getLogger(PeriodCloser.class);

  private final PeriodRepository periods;
  private final Finalizer finalizer;
  private final InvoicingProperties properties;

  PeriodCloser(PeriodRepository periods, Finalizer finalizer, InvoicingProperties properties) {
    this.periods = periods;
    this.finalizer = finalizer;
    this.properties = properties;
  }

  int closeDue(Instant now) {
    int closed = 0;
    for (long id : periods.openEndedBy(now.minus(properties.grace()))) {
      try {
        finalizer.finalizePeriod(id);
        closed++;
      } catch (RuntimeException e) {
        log.error("Could not finalize billing period {}; it stays OPEN and is retried on the next run", id, e);
      }
    }
    return closed;
  }
}
