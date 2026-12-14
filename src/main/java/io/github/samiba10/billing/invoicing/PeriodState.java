package io.github.samiba10.billing.invoicing;

/** {@code OPEN}: usage still accrues, nothing billed. {@code INVOICED}: finalized; never changes again. */
public enum PeriodState {
  OPEN,
  INVOICED
}
