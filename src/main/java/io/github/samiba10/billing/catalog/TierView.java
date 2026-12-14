package io.github.samiba10.billing.catalog;

/** Tier {@code [fromQty, toQty)}; {@code toQty == null} means unbounded. Prices in micro-dollars. */
public record TierView(long fromQty, Long toQty, long unitPriceMicros, long flatFeeMicros) {}
