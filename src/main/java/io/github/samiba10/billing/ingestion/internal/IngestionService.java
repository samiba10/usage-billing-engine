package io.github.samiba10.billing.ingestion.internal;

import io.github.samiba10.billing.catalog.CatalogApi;
import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.ingestion.EventInput;
import io.github.samiba10.billing.ingestion.IngestResult;
import io.github.samiba10.billing.ingestion.IngestStatus;
import io.github.samiba10.billing.ingestion.IngestionPort;
import io.github.samiba10.billing.shared.Hashing;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class IngestionService implements IngestionPort {

  static final int MAX_EVENT_ID_LENGTH = 128;

  private final UsageEventRepository events;
  private final CustomersApi customers;
  private final CatalogApi catalog;
  private final IngestionProperties properties;
  private final Clock clock;

  IngestionService(UsageEventRepository events, CustomersApi customers, CatalogApi catalog,
      IngestionProperties properties, Clock clock) {
    this.events = events;
    this.customers = customers;
    this.catalog = catalog;
    this.properties = properties;
    this.clock = clock;
  }

  /** Payload identity of an event: what must match for a repeat to be a DUPLICATE rather than a CONFLICT. */
  static String payloadHash(EventInput e) {
    return Hashing.sha256Hex(e.meterCode() + "|" + e.quantity() + "|" + e.occurredAt().toEpochMilli());
  }

  @Override
  @Transactional
  public List<IngestResult> ingest(List<EventInput> batch) {
    if (batch.isEmpty() || batch.size() > MAX_BATCH) {
      throw new IllegalArgumentException("batch must hold 1.." + MAX_BATCH + " events, was " + batch.size());
    }
    Instant now = Instant.now(clock);
    Instant latestAllowed = now.plus(properties.futureTolerance());
    Map<String, Optional<Long>> customerIds = new HashMap<>();
    Map<String, Boolean> meters = new HashMap<>();

    List<IngestResult> results = new ArrayList<>(batch.size());
    for (EventInput e : batch) {
      String rejection = rejection(e, latestAllowed);
      if (rejection == null && !meters.computeIfAbsent(e.meterCode(), c -> catalog.findMeter(c).isPresent())) {
        rejection = "unknown_meter";
      }
      Optional<Long> customerId = rejection == null
          ? customerIds.computeIfAbsent(e.customerRef(), customers::customerIdByExternalRef)
          : Optional.empty();
      if (rejection == null && customerId.isEmpty()) {
        rejection = "unknown_customer";
      }
      if (rejection != null) {
        results.add(new IngestResult(e.eventId(), IngestStatus.REJECTED, rejection));
        continue;
      }
      results.add(store(customerId.get(), e, now));
    }
    return results;
  }

  private IngestResult store(long customerId, EventInput e, Instant receivedAt) {
    String hash = payloadHash(e);
    boolean inserted = events.insertIfAbsent(customerId, e.eventId(), e.meterCode(), e.quantity(), e.occurredAt(),
        receivedAt, hash);
    if (inserted) {
      return new IngestResult(e.eventId(), IngestStatus.ACCEPTED, null);
    }
    String stored = events.storedHash(customerId, e.eventId()).orElseThrow();
    return stored.equals(hash)
        ? new IngestResult(e.eventId(), IngestStatus.DUPLICATE, null)
        : new IngestResult(e.eventId(), IngestStatus.CONFLICT, "payload_differs");
  }

  /** Checks that need no lookup, cheapest first. Null = no reason to reject. */
  private static String rejection(EventInput e, Instant latestAllowed) {
    if (e.eventId() == null || e.eventId().isBlank()) {
      return "blank_event_id";
    }
    if (e.eventId().length() > MAX_EVENT_ID_LENGTH) {
      return "event_id_too_long";
    }
    if (e.quantity() < 0) {
      return "negative_quantity";
    }
    if (e.occurredAt().isAfter(latestAllowed)) {
      return "future_event";
    }
    return null;
  }
}
