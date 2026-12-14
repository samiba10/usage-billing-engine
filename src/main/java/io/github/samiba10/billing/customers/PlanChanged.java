package io.github.samiba10.billing.customers;

import java.time.Instant;

/** Published when a plan change closes {@code oldSegmentId} and opens {@code newSegmentId} at {@code at}. */
public record PlanChanged(long subscriptionId, long oldSegmentId, long newSegmentId, Instant at) {}
