package io.github.samiba10.billing.ingestion;

/**
 * {@code ACCEPTED}: stored and will be billed. {@code DUPLICATE}: same id and payload seen before, not counted again.
 * {@code CONFLICT}: same id, different payload; the first one stands. {@code REJECTED}: invalid, not stored.
 */
public enum IngestStatus {
  ACCEPTED,
  DUPLICATE,
  CONFLICT,
  REJECTED
}
