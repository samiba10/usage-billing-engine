package io.github.samiba10.billing.customers;

import java.time.Instant;

/** Published when the subscription's last segment is closed at {@code at}. */
public record SubscriptionCancelled(long subscriptionId, Instant at) {}
