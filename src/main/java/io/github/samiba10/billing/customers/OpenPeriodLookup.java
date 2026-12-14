package io.github.samiba10.billing.customers;

import java.time.Instant;
import java.util.Optional;

/**
 * Where the subscription's open (not yet invoiced) billing period starts. Owned here, implemented by
 * {@code invoicing}, so that {@code customers} does not depend on {@code invoicing} (no module cycle).
 * Plan changes and cancellations before this instant would rewrite an invoiced period and are refused.
 */
public interface OpenPeriodLookup {

  Optional<Instant> openPeriodStart(long subscriptionId);
}
