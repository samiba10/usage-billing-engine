package io.github.samiba10.billing.ingestion;

import java.util.List;

/**
 * Entry point for usage events, whatever transport they come by (REST today, a queue adapter later).
 * Idempotent on {@code (customer, eventId)}; one result per input, in input order; one transaction per call.
 */
public interface IngestionPort {

  int MAX_BATCH = 1000;

  List<IngestResult> ingest(List<EventInput> events);
}
