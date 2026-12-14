package io.github.samiba10.billing.reconciliation;

/**
 * {@code OK}: billed quantity equals usage. {@code MISMATCH}: it does not (e.g. late events not yet re-rated).
 * {@code UNBILLED}: usage that no price covers - a meter the plan does not price, or usage after a cancellation.
 */
public enum ReconStatus {
  OK,
  MISMATCH,
  UNBILLED
}
