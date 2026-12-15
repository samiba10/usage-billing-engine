package io.github.samiba10.billing.invoicing.internal;

import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.invoicing.DocumentType;
import io.github.samiba10.billing.invoicing.InvoiceView;
import io.github.samiba10.billing.invoicing.InvoicingApi;
import io.github.samiba10.billing.invoicing.PeriodRef;
import io.github.samiba10.billing.shared.DomainException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class InvoicingService implements InvoicingApi {

  private static final Logger log = LoggerFactory.getLogger(InvoicingService.class);

  private final Finalizer finalizer;
  private final PeriodCloser closer;
  private final RerateService rerate;
  private final PeriodRater rater;
  private final PeriodRepository periods;
  private final DocumentRepository documents;
  private final CustomersApi customers;

  InvoicingService(Finalizer finalizer, PeriodCloser closer, RerateService rerate, PeriodRater rater, PeriodRepository periods,
      DocumentRepository documents, CustomersApi customers) {
    this.finalizer = finalizer;
    this.closer = closer;
    this.rerate = rerate;
    this.rater = rater;
    this.periods = periods;
    this.documents = documents;
    this.customers = customers;
  }

  @Override
  public InvoiceView finalizePeriod(long periodId) {
    return finalizer.finalizePeriod(periodId);
  }

  @Override
  public int closeDue(Instant now) {
    return closer.closeDue(now);
  }

  /** Each period through the transactional {@link RerateService}; one failure does not stop the others. */
  @Override
  public int rerateDue() {
    int issued = 0;
    for (long id : rerate.periodsNeedingRerate()) {
      try {
        if (rerate.rerate(id).isPresent()) {
          issued++;
        }
      } catch (RuntimeException e) {
        log.error("Could not re-rate billing period {}; retried on the next run", id, e);
      }
    }
    return issued;
  }

  @Override
  @Transactional(readOnly = true)
  public List<InvoiceView> latestDocuments(int limit) {
    return documents.latest(limit);
  }

  @Override
  @Transactional(readOnly = true)
  public List<PeriodRef> periodsOfCustomer(long customerId) {
    requireCustomer(customerId);
    return periods.ofCustomer(customerId);
  }

  @Override
  @Transactional(readOnly = true)
  public InvoiceView upcoming(long customerId) {
    requireCustomer(customerId);
    var period = periods.latestOpenOfCustomer(customerId).orElseThrow(() ->
        new DomainException("no_open_period", 404, "Customer " + customerId + " has no open billing period"));
    var rated = rater.rate(period);
    return new InvoiceView(0, null, DocumentType.INVOICE, period.id(), customerId, period.from(), period.to(),
        rated.totalMinor(), null, rated.inputsHash(), rated.lines());
  }

  @Override
  @Transactional(readOnly = true)
  public List<InvoiceView> documentsForPeriod(long periodId) {
    periods.findById(periodId).orElseThrow(() -> Finalizer.periodNotFound(periodId));
    return documents.ofPeriod(periodId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Long> invoicedPeriodIds() {
    return periods.invoicedIds();
  }

  @Override
  public Optional<InvoiceView> rerate(long periodId) {
    return rerate.rerate(periodId);
  }

  @Override
  public List<Long> periodsNeedingRerate() {
    return rerate.periodsNeedingRerate();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<PeriodRef> period(long periodId) {
    return periods.findById(periodId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<PeriodRef> openPeriod(long subscriptionId) {
    return periods.openOf(subscriptionId);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<PeriodRef> periodContaining(long subscriptionId, Instant at) {
    return periods.containing(subscriptionId, at);
  }

  @Transactional(readOnly = true)
  List<InvoiceView> documentsOfCustomer(long customerId) {
    requireCustomer(customerId);
    return documents.ofCustomer(customerId);
  }

  @Transactional(readOnly = true)
  InvoiceView document(String number) {
    return documents.byNumber(number)
        .orElseThrow(() -> new DomainException("invoice_not_found", 404, "No document " + number));
  }

  private void requireCustomer(long customerId) {
    if (!customers.customerExists(customerId)) {
      throw new DomainException("customer_not_found", 404, "No customer " + customerId);
    }
  }
}
