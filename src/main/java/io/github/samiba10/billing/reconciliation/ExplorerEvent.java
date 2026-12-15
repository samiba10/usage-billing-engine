package io.github.samiba10.billing.reconciliation;

import java.time.Instant;

/**
 * A stored usage event with what the billing side makes of it, derived when read (ADR-6).
 *
 * @param duplicateCount how many times it was sent again with the same payload
 * @param late its period was INVOICED before the event arrived ({@code receivedAt > finalizedAt}), so only
 *     a re-rate bills it
 * @param unbilledReason null when a price covers it; {@code no_subscription} when no segment of the
 *     customer contains {@code occurredAt}; {@code meter_not_priced} when that segment's plan has no price
 *     for the meter
 * @param periodId the billing period containing {@code occurredAt}, null if none (yet)
 */
public record ExplorerEvent(
    String eventId,
    String meterCode,
    long quantity,
    Instant occurredAt,
    Instant receivedAt,
    int duplicateCount,
    boolean late,
    String unbilledReason,
    Long periodId) {

  public static final String NO_SUBSCRIPTION = "no_subscription";
  public static final String METER_NOT_PRICED = "meter_not_priced";
}
