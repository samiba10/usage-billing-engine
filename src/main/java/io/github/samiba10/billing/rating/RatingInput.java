package io.github.samiba10.billing.rating;

import java.time.Instant;
import java.util.List;

/** A billing period {@code [periodFrom, periodTo)} and the segments inside it. */
public record RatingInput(Instant periodFrom, Instant periodTo, List<SegmentInput> segments) {

  public RatingInput {
    segments = List.copyOf(segments);
  }
}
