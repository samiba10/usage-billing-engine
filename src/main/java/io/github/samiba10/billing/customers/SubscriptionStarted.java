package io.github.samiba10.billing.customers;

import java.time.Instant;

/** Published in the transaction that creates the subscription. */
public record SubscriptionStarted(long subscriptionId, long customerId, Instant startedAt, int anchorDay) {}
