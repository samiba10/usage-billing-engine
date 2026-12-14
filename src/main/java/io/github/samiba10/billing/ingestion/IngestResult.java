package io.github.samiba10.billing.ingestion;

/** Outcome for one event; {@code reason} is set for REJECTED and CONFLICT, null otherwise. */
public record IngestResult(String eventId, IngestStatus status, String reason) {}
