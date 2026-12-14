package io.github.samiba10.billing.customers;

import java.time.Instant;

/** Part of a subscription on one plan version, {@code [from, to)}; {@code to == null} = still open. */
public record SegmentView(long id, long subscriptionId, long planVersionId, Instant from, Instant to) {}
