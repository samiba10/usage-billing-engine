package io.github.samiba10.billing.reconciliation;

/**
 * One meter of one invoiced period: raw usage from the events, the quantity billed across all the period's
 * documents, and {@code diff = rawQuantity - billedQuantity}.
 */
public record ReconciliationRow(
    long periodId, long customerId, String meterCode, long rawQuantity, long billedQuantity, long diff,
    ReconStatus status) {}
