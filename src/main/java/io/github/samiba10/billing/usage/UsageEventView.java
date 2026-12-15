package io.github.samiba10.billing.usage;

import java.time.Instant;

/** One stored usage event as sent, plus how many times it was sent again with the same payload. */
public record UsageEventView(
    String eventId, String meterCode, long quantity, Instant occurredAt, Instant receivedAt, int duplicateCount) {}
