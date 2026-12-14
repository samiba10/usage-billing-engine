package io.github.samiba10.billing.invoicing;

import java.time.Instant;

/** A billing period {@code [from, to)} of one subscription. {@code finalizedAt} is null while OPEN. */
public record PeriodRef(
    long id, long subscriptionId, long customerId, Instant from, Instant to, PeriodState state, Instant finalizedAt) {}
