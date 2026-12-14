package io.github.samiba10.billing.customers;

import java.time.Instant;

/** A half-open time range {@code [from, to)}: an instant equal to {@code to} belongs to the next period. */
public record Period(Instant from, Instant to) {

  public Period {
    if (!from.isBefore(to)) {
      throw new IllegalArgumentException("period must end after it starts: " + from + " .. " + to);
    }
  }

  public boolean contains(Instant at) {
    return !at.isBefore(from) && at.isBefore(to);
  }
}
