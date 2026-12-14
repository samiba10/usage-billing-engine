package io.github.samiba10.billing.catalog;

import java.util.List;

/**
 * One price of a plan version. {@code amountMicros} is the FLAT fee per full period, the PER_UNIT unit
 * price, or the PACKAGE block price; {@code meterCode} is null for FLAT; {@code tiers} for TIERED and VOLUME.
 */
public record PriceView(
    long id, PriceType type, String meterCode, long amountMicros, long packageSize, List<TierView> tiers) {}
