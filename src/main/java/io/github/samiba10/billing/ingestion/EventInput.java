package io.github.samiba10.billing.ingestion;

import java.time.Instant;

/** One usage event as the seller sends it. {@code (customerRef, eventId)} is the idempotency key. */
public record EventInput(String eventId, String customerRef, String meterCode, long quantity, Instant occurredAt) {}
