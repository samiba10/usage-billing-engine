package io.github.samiba10.billing.invoicing.internal;

import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.invoicing.DocumentType;
import io.github.samiba10.billing.invoicing.InvoiceView;
import io.github.samiba10.billing.invoicing.PeriodState;
import io.github.samiba10.billing.shared.DomainException;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns an OPEN period into an INVOICE, all in one transaction: lock the period row, rate it, take the next
 * number, store document + lines + rating run, mark the period INVOICED, open the next one. Two callers on
 * the same period queue on the row lock; the second finds it INVOICED and gets the same invoice back.
 */
@Component
class Finalizer {

  private final PeriodRepository periods;
  private final DocumentRepository documents;
  private final DocumentNumbers numbers;
  private final PeriodRater rater;
  private final PeriodOpener opener;
  private final CustomersApi customers;
  private final InvoicingProperties properties;
  private final Clock clock;

  Finalizer(PeriodRepository periods, DocumentRepository documents, DocumentNumbers numbers, PeriodRater rater,
      PeriodOpener opener, CustomersApi customers, InvoicingProperties properties, Clock clock) {
    this.periods = periods;
    this.documents = documents;
    this.numbers = numbers;
    this.rater = rater;
    this.opener = opener;
    this.customers = customers;
    this.properties = properties;
    this.clock = clock;
  }

  @Transactional
  InvoiceView finalizePeriod(long periodId) {
    var period = periods.lockById(periodId).orElseThrow(() -> periodNotFound(periodId));
    if (period.state() == PeriodState.INVOICED) {
      return documents.invoiceOfPeriod(periodId)
          .orElseThrow(() -> new IllegalStateException("period " + periodId + " is INVOICED without an invoice"));
    }
    Instant now = clock.instant();
    Instant closesAt = period.to().plus(properties.grace());
    if (closesAt.isAfter(now)) {
      throw new DomainException("grace_not_elapsed", 409,
          "Period " + periodId + " can be finalized from " + closesAt + " (end + grace " + properties.grace() + ")");
    }
    var rated = rater.rate(period);
    var invoice = new InvoiceView(0, numbers.next(), DocumentType.INVOICE, periodId, period.customerId(),
        period.from(), period.to(), rated.totalMinor(), now, rated.inputsHash(), rated.lines());
    long documentId = documents.insert(invoice);
    documents.insertRatingRun(periodId, documentId, rated.inputsHash(), rated.eventCount(), rated.totalsJson(), now);
    periods.markInvoiced(periodId, now);
    opener.openFrom(customers.subscription(period.subscriptionId()), period.to());
    return documents.byId(documentId).orElseThrow();
  }

  static DomainException periodNotFound(long id) {
    return new DomainException("period_not_found", 404, "No billing period " + id);
  }
}
