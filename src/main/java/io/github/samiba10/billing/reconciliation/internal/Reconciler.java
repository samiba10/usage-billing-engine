package io.github.samiba10.billing.reconciliation.internal;

import io.github.samiba10.billing.catalog.CatalogApi;
import io.github.samiba10.billing.catalog.PriceView;
import io.github.samiba10.billing.customers.BillingCalendar;
import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.invoicing.InvoiceLineView;
import io.github.samiba10.billing.invoicing.InvoicingApi;
import io.github.samiba10.billing.invoicing.PeriodRef;
import io.github.samiba10.billing.invoicing.PeriodState;
import io.github.samiba10.billing.reconciliation.ReconStatus;
import io.github.samiba10.billing.reconciliation.ReconciliationRow;
import io.github.samiba10.billing.shared.DomainException;
import io.github.samiba10.billing.usage.UsageApi;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Compares one invoiced period's raw usage with what its documents billed. Segment by segment: usage on a
 * meter the segment's plan prices must equal the quantity billed for that segment and meter (so MAX meters
 * are compared per segment, never summed first); usage on a meter it does not price, and usage between a
 * cancellation and the end of the anniversary period, is UNBILLED.
 */
@Component
class Reconciler {

  private final InvoicingApi invoicing;
  private final CustomersApi customers;
  private final CatalogApi catalog;
  private final UsageApi usage;

  Reconciler(InvoicingApi invoicing, CustomersApi customers, CatalogApi catalog, UsageApi usage) {
    this.invoicing = invoicing;
    this.customers = customers;
    this.catalog = catalog;
    this.usage = usage;
  }

  private record SegmentMeter(long segmentId, String meterCode) {}

  /** Per meter: priced usage vs billed, and whether any segment disagreed. */
  private static final class Priced {
    long raw;
    long billed;
    boolean mismatch;
  }

  List<ReconciliationRow> reconcile(long periodId) {
    PeriodRef period = invoicing.period(periodId).orElseThrow(() ->
        new DomainException("period_not_found", 404, "No billing period " + periodId));
    if (period.state() != PeriodState.INVOICED) {
      throw new DomainException("period_not_invoiced", 409, "Period " + periodId + " is still OPEN");
    }
    Map<SegmentMeter, Long> billed = new HashMap<>();
    for (var doc : invoicing.documentsForPeriod(periodId)) {
      for (InvoiceLineView line : doc.lines()) {
        if (line.meterCode() != null) {
          billed.merge(new SegmentMeter(line.segmentId(), line.meterCode()), line.quantity(), Math::addExact);
        }
      }
    }

    Map<String, Priced> priced = new TreeMap<>();
    Map<String, Long> unbilled = new TreeMap<>();
    for (var segment : customers.segmentsOverlapping(period.subscriptionId(), period.from(), period.to())) {
      Instant from = segment.from().isAfter(period.from()) ? segment.from() : period.from();
      Instant to = segment.to() == null || segment.to().isAfter(period.to()) ? period.to() : segment.to();
      Map<String, Long> raw = usage.totals(period.customerId(), from, to).byMeter();
      Set<String> pricedMeters = catalog.effectiveForBilling(segment.planVersionId()).prices().stream()
          .map(PriceView::meterCode).filter(Objects::nonNull).collect(Collectors.toSet());
      for (String meter : pricedMeters) {
        long r = raw.getOrDefault(meter, 0L);
        long b = billed.getOrDefault(new SegmentMeter(segment.id(), meter), 0L);
        if (r == 0 && b == 0 && !billed.containsKey(new SegmentMeter(segment.id(), meter))) {
          continue; // nothing used, nothing billed: no row
        }
        var p = priced.computeIfAbsent(meter, m -> new Priced());
        p.raw = Math.addExact(p.raw, r);
        p.billed = Math.addExact(p.billed, b);
        p.mismatch |= r != b;
      }
      raw.forEach((meter, quantity) -> {
        if (!pricedMeters.contains(meter)) {
          unbilled.merge(meter, quantity, Math::addExact);
        }
      });
    }
    afterCancellation(period).forEach((meter, quantity) -> unbilled.merge(meter, quantity, Math::addExact));

    var rows = new ArrayList<ReconciliationRow>();
    var meters = new java.util.TreeSet<String>(priced.keySet());
    meters.addAll(unbilled.keySet());
    for (String meter : meters) {
      var p = priced.get(meter);
      if (p != null) {
        rows.add(new ReconciliationRow(periodId, period.customerId(), meter, p.raw, p.billed,
            Math.subtractExact(p.raw, p.billed), p.mismatch ? ReconStatus.MISMATCH : ReconStatus.OK));
      }
      Long u = unbilled.get(meter);
      if (u != null && u != 0) {
        rows.add(new ReconciliationRow(periodId, period.customerId(), meter, u, 0, u, ReconStatus.UNBILLED));
      }
    }
    return rows;
  }

  /** Usage from a cancellation that cut the period short to where the anniversary period would have ended. */
  private Map<String, Long> afterCancellation(PeriodRef period) {
    var subscription = customers.subscription(period.subscriptionId());
    if (subscription.cancelledAt() == null || !subscription.cancelledAt().equals(period.to())) {
      return Map.of();
    }
    Instant anniversaryEnd = BillingCalendar.periodStarting(period.from(), subscription.anchorDay()).to();
    if (!anniversaryEnd.isAfter(period.to())) {
      return Map.of();
    }
    return usage.totals(period.customerId(), period.to(), anniversaryEnd).byMeter();
  }
}
