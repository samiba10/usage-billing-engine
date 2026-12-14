package io.github.samiba10.billing.invoicing.internal;

import io.github.samiba10.billing.catalog.CatalogApi;
import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.invoicing.DocumentType;
import io.github.samiba10.billing.invoicing.InvoiceLineView;
import io.github.samiba10.billing.invoicing.InvoiceView;
import io.github.samiba10.billing.invoicing.PeriodRef;
import io.github.samiba10.billing.invoicing.PeriodState;
import io.github.samiba10.billing.shared.DomainException;
import io.github.samiba10.billing.usage.UsageApi;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Re-rating (ADR-11): rate the INVOICED period again with today's usage and corrected prices, compare per
 * {@code (segment, meter or FLAT)} with what all its documents billed so far, and issue one ADJUSTMENT for
 * the differences. Existing documents are never changed.
 */
@Component
class RerateService {

  private final PeriodRepository periods;
  private final DocumentRepository documents;
  private final DocumentNumbers numbers;
  private final PeriodRater rater;
  private final CustomersApi customers;
  private final CatalogApi catalog;
  private final UsageApi usage;
  private final JsonMapper json;
  private final Clock clock;

  RerateService(PeriodRepository periods, DocumentRepository documents, DocumentNumbers numbers, PeriodRater rater,
      CustomersApi customers, CatalogApi catalog, UsageApi usage, JsonMapper json, Clock clock) {
    this.periods = periods;
    this.documents = documents;
    this.numbers = numbers;
    this.rater = rater;
    this.customers = customers;
    this.catalog = catalog;
    this.usage = usage;
    this.json = json;
    this.clock = clock;
  }

  /** What a line is compared by: its segment and meter; all FLAT fees of a segment count as one key. */
  private record Key(long segmentId, String meterCode) {
    static Key of(InvoiceLineView line) {
      return new Key(line.segmentId(), line.meterCode());
    }
  }

  /** Running totals for one key; {@code priceId} and {@code explanation} of the line that last fed it. */
  private static final class Sum {
    long quantity;
    long amount;
    long priceId;
    String explanation;

    void add(InvoiceLineView line) {
      quantity = Math.addExact(quantity, line.quantity());
      amount = Math.addExact(amount, line.amountMinor());
      priceId = line.priceId();
      explanation = line.explanation();
    }
  }

  @Transactional
  Optional<InvoiceView> rerate(long periodId) {
    var period = periods.lockById(periodId).orElseThrow(() -> Finalizer.periodNotFound(periodId));
    if (period.state() != PeriodState.INVOICED) {
      throw new DomainException("period_not_invoiced", 409,
          "Period " + periodId + " is still OPEN: it is billed by finalize, not re-rated");
    }
    var rated = rater.rate(period);
    Map<Key, Sum> billed = new HashMap<>();
    for (var doc : documents.ofPeriod(periodId)) {
      doc.lines().forEach(line -> billed.computeIfAbsent(Key.of(line), k -> new Sum()).add(line));
    }
    Map<Key, Sum> now = new LinkedHashMap<>(); // rating order: segment start, then price id
    rated.lines().forEach(line -> now.computeIfAbsent(Key.of(line), k -> new Sum()).add(line));
    billed.keySet().stream().filter(k -> !now.containsKey(k)).forEach(k -> now.put(k, new Sum()));

    var lines = new ArrayList<InvoiceLineView>();
    long total = 0;
    for (var entry : now.entrySet()) {
      var key = entry.getKey();
      var fresh = entry.getValue();
      var old = billed.getOrDefault(key, new Sum());
      long dq = Math.subtractExact(fresh.quantity, old.quantity);
      long da = Math.subtractExact(fresh.amount, old.amount);
      if (dq == 0 && da == 0) {
        continue;
      }
      long priceId = fresh.explanation != null ? fresh.priceId : old.priceId;
      String explanation = "billed " + old.quantity + " units / " + old.amount + "¢, now " + fresh.quantity
          + " units / " + fresh.amount + "¢" + (fresh.explanation != null ? ": " + fresh.explanation : "");
      lines.add(new InvoiceLineView(key.segmentId(), priceId, key.meterCode(), dq, da, explanation));
      total = Math.addExact(total, da);
    }
    if (lines.isEmpty()) {
      return Optional.empty();
    }
    Instant at = clock.instant();
    var adjustment = new InvoiceView(0, numbers.next(), DocumentType.ADJUSTMENT, periodId, period.customerId(),
        period.from(), period.to(), total, at, rated.inputsHash(), lines);
    long documentId = documents.insert(adjustment);
    documents.insertRatingRun(periodId, documentId, rated.inputsHash(), rated.eventCount(), rated.totalsJson(), at);
    return documents.byId(documentId);
  }

  @Transactional(readOnly = true)
  List<Long> periodsNeedingRerate() {
    var result = new ArrayList<Long>();
    for (long id : periods.invoicedIds()) {
      var period = periods.findById(id).orElseThrow();
      if (hasLateEvents(period) || hasNewCorrection(period)) {
        result.add(id);
      }
    }
    return result;
  }

  private boolean hasLateEvents(PeriodRef period) {
    Instant lastBilled = documents.latestFinalizedAt(period.id()).orElse(period.finalizedAt());
    return usage.receivedAfter(period.customerId(), period.from(), period.to(), lastBilled) > 0;
  }

  /** A segment whose effective (corrected) plan version is not the one its last rating used. */
  private boolean hasNewCorrection(PeriodRef period) {
    Map<Long, Long> ratedVersions = new HashMap<>();
    documents.latestTotalsJson(period.id()).ifPresent(text -> json.readTree(text).forEach(segment ->
        ratedVersions.put(segment.path("segmentId").asLong(),
            segment.path(segment.has("ratedVersionId") ? "ratedVersionId" : "planVersionId").asLong())));
    for (var segment : customers.segmentsOverlapping(period.subscriptionId(), period.from(), period.to())) {
      long effective = catalog.effectiveForBilling(segment.planVersionId()).id();
      if (!Long.valueOf(effective).equals(ratedVersions.get(segment.id()))) {
        return true;
      }
    }
    return false;
  }
}
