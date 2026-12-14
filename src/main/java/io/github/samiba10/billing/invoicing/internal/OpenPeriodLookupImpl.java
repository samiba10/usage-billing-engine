package io.github.samiba10.billing.invoicing.internal;

import io.github.samiba10.billing.customers.OpenPeriodLookup;
import io.github.samiba10.billing.invoicing.PeriodRef;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Tells {@code customers} where the open period starts, so it refuses changes that would rewrite an invoice. */
@Component
class OpenPeriodLookupImpl implements OpenPeriodLookup {

  private final PeriodRepository periods;

  OpenPeriodLookupImpl(PeriodRepository periods) {
    this.periods = periods;
  }

  @Override
  public Optional<Instant> openPeriodStart(long subscriptionId) {
    return periods.openOf(subscriptionId).map(PeriodRef::from);
  }
}
