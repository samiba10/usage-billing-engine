package io.github.samiba10.billing.usage;

import java.time.Instant;
import java.util.Set;

/** Read-only queries over stored usage events. Ranges are half-open: {@code from <= occurredAt < to}. */
public interface UsageApi {

  /** Per meter: SUM of quantities, or MAX for MAX meters. Overflow -> {@link ArithmeticException}. */
  UsageTotals totals(long customerId, Instant from, Instant to);

  /** Events in the range that arrived after {@code receivedAfter} - how invoicing spots late events. */
  long receivedAfter(long customerId, Instant from, Instant to, Instant receivedAfter);

  /** Meters that have at least one event in the range. */
  Set<String> meterCodes(long customerId, Instant from, Instant to);
}
