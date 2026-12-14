package io.github.samiba10.billing.rating;

import io.github.samiba10.billing.catalog.PriceType;

/**
 * One priced line: a price of a segment's plan version. {@code quantity} is the meter total for usage prices
 * and the segment length in seconds for FLAT; {@code meterCode} is null for FLAT. {@code amountMinor} is in
 * cents, rounded once.
 */
public record RatedLine(
    long segmentId,
    long priceId,
    PriceType type,
    String meterCode,
    long quantity,
    long amountMinor,
    String explanation) {}
