package io.github.samiba10.billing.invoicing.internal;

import io.github.samiba10.billing.catalog.CatalogApi;
import io.github.samiba10.billing.customers.BillingCalendar;
import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.invoicing.InvoiceLineView;
import io.github.samiba10.billing.invoicing.PeriodRef;
import io.github.samiba10.billing.rating.InputsHash;
import io.github.samiba10.billing.rating.RatingEngine;
import io.github.samiba10.billing.rating.RatingInput;
import io.github.samiba10.billing.rating.SegmentInput;
import io.github.samiba10.billing.usage.UsageApi;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Gathers what a period is rated from - its segments (clipped to the period), each segment's plan version
 * and usage - and runs the {@link RatingEngine}. Proration uses the full anniversary period, so a period cut
 * short by a cancellation pays only the share it used (ADR-8).
 */
@Component
class PeriodRater {

  private final CustomersApi customers;
  private final CatalogApi catalog;
  private final UsageApi usage;
  private final JsonMapper json;

  PeriodRater(CustomersApi customers, CatalogApi catalog, UsageApi usage, JsonMapper json) {
    this.customers = customers;
    this.catalog = catalog;
    this.usage = usage;
    this.json = json;
  }

  record Rated(List<InvoiceLineView> lines, long totalMinor, String inputsHash, long eventCount, String totalsJson) {}

  Rated rate(PeriodRef period) {
    var subscription = customers.subscription(period.subscriptionId());
    var anniversary = BillingCalendar.periodStarting(period.from(), subscription.anchorDay());
    var segments = new ArrayList<SegmentInput>();
    var totals = new ArrayList<Map<String, Object>>();
    long eventCount = 0;
    for (var segment : customers.segmentsOverlapping(period.subscriptionId(), period.from(), period.to())) {
      Instant from = later(segment.from(), period.from());
      Instant to = segment.to() == null ? period.to() : earlier(segment.to(), period.to());
      var used = usage.totals(period.customerId(), from, to);
      eventCount += used.eventCount();
      var plan = catalog.effectiveForBilling(segment.planVersionId()); // follows corrections (ADR-4)
      segments.add(new SegmentInput(segment.id(), plan, from, to, used.byMeter()));
      var entry = new LinkedHashMap<String, Object>();
      entry.put("segmentId", segment.id());
      entry.put("planVersionId", segment.planVersionId());
      entry.put("ratedVersionId", plan.id()); // after corrections: what re-rating compares against
      entry.put("from", from.toString());
      entry.put("to", to.toString());
      entry.put("usage", used.byMeter());
      entry.put("eventCount", used.eventCount());
      totals.add(entry);
    }
    var input = new RatingInput(anniversary.from(), anniversary.to(), segments);
    var rated = RatingEngine.rate(input);
    long total = 0;
    var lines = new ArrayList<InvoiceLineView>();
    for (var l : rated) {
      total = Math.addExact(total, l.amountMinor());
      lines.add(new InvoiceLineView(l.segmentId(), l.priceId(), l.meterCode(), l.quantity(), l.amountMinor(),
          l.explanation()));
    }
    return new Rated(lines, total, InputsHash.of(input), eventCount, json.writeValueAsString(totals));
  }

  private static Instant later(Instant a, Instant b) {
    return a.isAfter(b) ? a : b;
  }

  private static Instant earlier(Instant a, Instant b) {
    return a.isBefore(b) ? a : b;
  }
}
