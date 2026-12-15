package io.github.samiba10.billing.invoicing;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Billing periods and finalized documents. Unknown ids throw a 404 {@code DomainException}. */
public interface InvoicingApi {

  /**
   * Finalizes the period in one transaction: rates it, takes the next document number, stores the invoice
   * and opens the next period. Idempotent: an INVOICED period returns its existing invoice.
   *
   * @throws io.github.samiba10.billing.shared.DomainException 409 {@code grace_not_elapsed} if
   *     {@code to + grace} is still in the future
   */
  InvoiceView finalizePeriod(long periodId);

  /** Finalizes every OPEN period with {@code to + grace <= now}, each in its own transaction; returns how many. */
  int closeDue(Instant now);

  /** Re-rates every period in {@link #periodsNeedingRerate()}, each in its own transaction; returns adjustments issued. */
  int rerateDue();

  /** The newest documents of all customers, newest number first. */
  List<InvoiceView> latestDocuments(int limit);

  /** The customer's billing periods, newest first. Unknown customer -> 404 {@code customer_not_found}. */
  List<PeriodRef> periodsOfCustomer(long customerId);

  /** What the customer's open period would bill if it closed now with the usage so far. Not stored. */
  InvoiceView upcoming(long customerId);

  /** Every document (invoice, then adjustments) of the period, in number order. */
  List<InvoiceView> documentsForPeriod(long periodId);

  /** Ids of all INVOICED periods, ascending. */
  List<Long> invoicedPeriodIds();

  /**
   * Re-rates an INVOICED period with today's usage and corrected prices, and bills the difference with what
   * its documents already billed as one ADJUSTMENT (negative amounts are credits). Existing documents are
   * never touched. Empty when nothing differs - and then no number is taken.
   *
   * @throws io.github.samiba10.billing.shared.DomainException 409 {@code period_not_invoiced} for an OPEN period
   */
  Optional<InvoiceView> rerate(long periodId);

  /**
   * INVOICED periods that may bill differently now: events in the period received after its latest document,
   * or a segment whose plan version was corrected since it was last rated. Ascending ids.
   */
  List<Long> periodsNeedingRerate();

  /** A billing period by id, OPEN or INVOICED. */
  Optional<PeriodRef> period(long periodId);

  /** The subscription's OPEN period, if it has one. */
  Optional<PeriodRef> openPeriod(long subscriptionId);

  /** The subscription's period whose {@code [from, to)} contains {@code at}, OPEN or INVOICED, if one exists. */
  Optional<PeriodRef> periodContaining(long subscriptionId, Instant at);
}
