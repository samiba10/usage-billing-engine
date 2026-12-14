package io.github.samiba10.billing.catalog;

import java.time.Instant;
import java.util.List;

/**
 * An immutable set of prices. {@code locked} once a subscription uses it; a locked version is fixed by a
 * correction, a new version that {@code correctedById} points to.
 */
public record PlanVersionView(
    long id,
    String planCode,
    int version,
    Instant effectiveFrom,
    boolean locked,
    Long correctedById,
    List<PriceView> prices) {}
