package io.github.samiba10.billing.reconciliation.internal;

import io.github.samiba10.billing.catalog.CatalogApi;
import io.github.samiba10.billing.catalog.PriceView;
import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.customers.SegmentView;
import io.github.samiba10.billing.invoicing.InvoicingApi;
import io.github.samiba10.billing.invoicing.PeriodRef;
import io.github.samiba10.billing.invoicing.PeriodState;
import io.github.samiba10.billing.reconciliation.ExplorerEvent;
import io.github.samiba10.billing.shared.DomainException;
import io.github.samiba10.billing.usage.UsageApi;
import io.github.samiba10.billing.usage.UsageEventView;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Looks up a customer's events and flags each one the way billing sees it: which period it falls in,
 * whether it arrived after that period was invoiced, and why it bills nothing, if it does not. Prices come
 * from the end of the segment's correction chain, as in billing and reconciliation.
 */
@Service
class EventExplorer {

  private final UsageApi usage;
  private final CustomersApi customers;
  private final CatalogApi catalog;
  private final InvoicingApi invoicing;

  EventExplorer(UsageApi usage, CustomersApi customers, CatalogApi catalog, InvoicingApi invoicing) {
    this.usage = usage;
    this.customers = customers;
    this.catalog = catalog;
    this.invoicing = invoicing;
  }

  @Transactional(readOnly = true)
  List<ExplorerEvent> events(long customerId, String eventIdPrefix, int limit) {
    if (!customers.customerExists(customerId)) {
      throw new DomainException("customer_not_found", 404, "No customer " + customerId);
    }
    Map<Long, Set<String>> pricedMeters = new HashMap<>();
    return usage.events(customerId, eventIdPrefix, limit).stream()
        .map(e -> flag(customerId, e, pricedMeters))
        .toList();
  }

  private ExplorerEvent flag(long customerId, UsageEventView e, Map<Long, Set<String>> pricedMeters) {
    Optional<SegmentView> segment = customers.activeSegmentAt(customerId, e.occurredAt());
    if (segment.isEmpty()) {
      return explored(e, false, ExplorerEvent.NO_SUBSCRIPTION, null);
    }
    Set<String> priced = pricedMeters.computeIfAbsent(segment.get().planVersionId(), this::meterCodesPriced);
    String unbilled = priced.contains(e.meterCode()) ? null : ExplorerEvent.METER_NOT_PRICED;
    Optional<PeriodRef> period = invoicing.periodContaining(segment.get().subscriptionId(), e.occurredAt());
    boolean late = period
        .filter(p -> p.state() == PeriodState.INVOICED && e.receivedAt().isAfter(p.finalizedAt()))
        .isPresent();
    return explored(e, late, unbilled, period.map(PeriodRef::id).orElse(null));
  }

  private Set<String> meterCodesPriced(long planVersionId) {
    return catalog.effectiveForBilling(planVersionId).prices().stream()
        .map(PriceView::meterCode)
        .filter(Objects::nonNull)
        .collect(Collectors.toSet());
  }

  private static ExplorerEvent explored(UsageEventView e, boolean late, String unbilledReason, Long periodId) {
    return new ExplorerEvent(e.eventId(), e.meterCode(), e.quantity(), e.occurredAt(), e.receivedAt(),
        e.duplicateCount(), late, unbilledReason, periodId);
  }
}
