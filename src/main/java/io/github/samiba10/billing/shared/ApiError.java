package io.github.samiba10.billing.shared;

import java.time.Instant;

/** Body of every error response. {@code code} is stable and machine-readable, e.g. {@code amount_overflow}. */
public record ApiError(String code, String message, Instant timestamp) {}
