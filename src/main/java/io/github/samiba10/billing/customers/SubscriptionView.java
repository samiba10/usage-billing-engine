package io.github.samiba10.billing.customers;

import java.time.Instant;
import java.util.List;

/** A subscription and its segments in time order. {@code cancelledAt == null} = not cancelled. */
public record SubscriptionView(
    long id, long customerId, int anchorDay, Instant startedAt, Instant cancelledAt, List<SegmentView> segments) {}
