package io.github.samiba10.billing.rating;

import io.github.samiba10.billing.catalog.PlanVersionView;
import io.github.samiba10.billing.catalog.PriceType;
import io.github.samiba10.billing.catalog.PriceView;
import io.github.samiba10.billing.catalog.TierView;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Plans and inputs for rating tests. The `pro` tiers are the Task 3 fixture. */
final class RatingFixtures {

  static final Instant PERIOD_FROM = Instant.parse("2027-01-01T00:00:00Z");
  static final Duration THIRTY_DAYS = Duration.ofDays(30);
  static final Instant PERIOD_TO = PERIOD_FROM.plus(THIRTY_DAYS);

  static final List<TierView> PRO_TIERS = List.of(
      new TierView(0, 1000L, 0, 0),
      new TierView(1000, 10000L, 1000, 0),
      new TierView(10000, null, 500, 0));

  private RatingFixtures() {}

  static PlanVersionView plan(PriceView... prices) {
    return new PlanVersionView(1, "pro", 1, PERIOD_FROM, true, null, List.of(prices));
  }

  static PriceView flatPrice(long id, long amountMicros) {
    return new PriceView(id, PriceType.FLAT, null, amountMicros, 0, List.of());
  }

  static PriceView usagePrice(long id, PriceType type, String meter, long amountMicros, long packageSize, List<TierView> tiers) {
    return new PriceView(id, type, meter, amountMicros, packageSize, tiers);
  }

  /** The `pro` plan: FLAT $49 + TIERED api_calls. */
  static PlanVersionView pro() {
    return plan(flatPrice(10, 49_000_000), usagePrice(11, PriceType.TIERED, "api_calls", 0, 0, PRO_TIERS));
  }

  static SegmentInput fullPeriod(long segmentId, PlanVersionView plan, Map<String, Long> usage) {
    return new SegmentInput(segmentId, plan, PERIOD_FROM, PERIOD_TO, usage);
  }

  static RatingInput input(SegmentInput... segments) {
    return new RatingInput(PERIOD_FROM, PERIOD_TO, List.of(segments));
  }
}
