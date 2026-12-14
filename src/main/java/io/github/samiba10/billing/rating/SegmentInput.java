package io.github.samiba10.billing.rating;

import io.github.samiba10.billing.catalog.PlanVersionView;
import java.time.Instant;
import java.util.Map;

/**
 * One subscription segment to rate: the plan version in force over {@code [from, to)} and the usage totals
 * for that range, by meter code.
 */
public record SegmentInput(long segmentId, PlanVersionView plan, Instant from, Instant to, Map<String, Long> usage) {

  public SegmentInput {
    usage = Map.copyOf(usage);
  }
}
