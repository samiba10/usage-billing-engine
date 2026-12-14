package io.github.samiba10.billing.rating;

import static io.github.samiba10.billing.rating.RatingFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.catalog.PriceType;
import io.github.samiba10.billing.catalog.TierView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

/** Invariants of the engine, 1,000 tries each. */
class RatingPropertiesTest {

  private static long amount(PriceType type, long amountMicros, List<TierView> tiers, long q) {
    var price = usagePrice(1, type, "api_calls", amountMicros, 0, tiers);
    return RatingEngine.rate(input(fullPeriod(1, plan(price), Map.of("api_calls", q)))).get(0).amountMinor();
  }

  @Provide
  Arbitrary<List<TierView>> tiers() {
    // 1-5 contiguous tiers from 0, each with a unit price and a flat fee, the last unbounded
    return Combinators.combine(
            Arbitraries.longs().between(1, 50_000).list().ofMinSize(0).ofMaxSize(4),
            Arbitraries.longs().between(0, 5_000_000).list().ofSize(5),
            Arbitraries.longs().between(0, 10_000_000).list().ofSize(5))
        .as((widths, prices, fees) -> {
          var result = new ArrayList<TierView>();
          long from = 0;
          for (int i = 0; i < widths.size(); i++) {
            result.add(new TierView(from, from + widths.get(i), prices.get(i), fees.get(i)));
            from += widths.get(i);
          }
          result.add(new TierView(from, null, prices.get(widths.size()), fees.get(widths.size())));
          return List.copyOf(result);
        });
  }

  @Property(tries = 1000)
  void tieredIsNonDecreasingInQuantity(
      @ForAll("tiers") List<TierView> tiers,
      @ForAll @LongRange(min = 0, max = 1_000_000) long q,
      @ForAll @LongRange(min = 0, max = 100_000) long more) {
    assertThat(amount(PriceType.TIERED, 0, tiers, q + more)).isGreaterThanOrEqualTo(amount(PriceType.TIERED, 0, tiers, q));
  }

  @Property(tries = 1000)
  void singleTierTieredEqualsVolumeEqualsPerUnit(
      @ForAll @LongRange(min = 0, max = 100_000_000) long unitMicros,
      @ForAll @LongRange(min = 0, max = 10_000_000) long q) {
    var oneTier = List.of(new TierView(0, null, unitMicros, 0));
    long perUnit = amount(PriceType.PER_UNIT, unitMicros, List.of(), q);
    assertThat(amount(PriceType.TIERED, 0, oneTier, q)).isEqualTo(perUnit);
    assertThat(amount(PriceType.VOLUME, 0, oneTier, q)).isEqualTo(perUnit);
  }

  @Property(tries = 1000)
  void flatOverContiguousSegmentsSumsToTheFullFeeWithinNMinusOneCents(
      @ForAll @LongRange(min = 0, max = 10_000_000_000L) long feeMicros,
      @ForAll @IntRange(min = 1, max = 10) int n,
      @ForAll("cutSeeds") List<Long> seeds) {
    long periodSeconds = THIRTY_DAYS.toSeconds();
    // n-1 distinct cut points inside the period
    var cuts = seeds.stream().map(s -> 1 + Math.floorMod(s, periodSeconds - 1)).distinct().sorted().limit(n - 1L).toList();
    var bounds = new ArrayList<Instant>();
    bounds.add(PERIOD_FROM);
    cuts.forEach(c -> bounds.add(PERIOD_FROM.plusSeconds(c)));
    bounds.add(PERIOD_TO);
    var plan = plan(flatPrice(1, feeMicros));
    var segments = new ArrayList<SegmentInput>();
    for (int i = 0; i + 1 < bounds.size(); i++) {
      segments.add(new SegmentInput(i, plan, bounds.get(i), bounds.get(i + 1), Map.of()));
    }
    long sum = RatingEngine.rate(new RatingInput(PERIOD_FROM, PERIOD_TO, segments)).stream()
        .mapToLong(RatedLine::amountMinor).sum();
    long full = io.github.samiba10.billing.shared.Money.microsToMinor(feeMicros);
    assertThat(Math.abs(sum - full)).isLessThanOrEqualTo(segments.size() - 1L);
  }

  @Provide
  Arbitrary<List<Long>> cutSeeds() {
    return Arbitraries.longs().list().ofSize(9);
  }

  @Provide
  Arbitrary<RatingInput> inputs() {
    return Combinators.combine(
            Arbitraries.longs().between(0, 2_000_000).list().ofMinSize(1).ofMaxSize(4),
            Arbitraries.longs().between(0, 500_000).list().ofMinSize(1).ofMaxSize(4))
        .as((calls, storage) -> {
          int n = Math.min(calls.size(), storage.size());
          var segments = new ArrayList<SegmentInput>();
          var step = THIRTY_DAYS.dividedBy(n);
          for (int i = 0; i < n; i++) {
            var from = PERIOD_FROM.plus(step.multipliedBy(i));
            var to = i == n - 1 ? PERIOD_TO : from.plus(step);
            segments.add(new SegmentInput(i + 1, pro(), from, to,
                Map.of("api_calls", calls.get(i), "storage_mb_hours", storage.get(i))));
          }
          return new RatingInput(PERIOD_FROM, PERIOD_TO, segments);
        });
  }

  @Property(tries = 1000)
  void rateIsDeterministic(@ForAll("inputs") RatingInput in) {
    assertThat(RatingEngine.rate(in)).isEqualTo(RatingEngine.rate(in));
    var reversed = new RatingInput(in.periodFrom(), in.periodTo(), in.segments().reversed());
    assertThat(RatingEngine.rate(reversed)).isEqualTo(RatingEngine.rate(in));
  }

  @Property(tries = 1000)
  void inputsHashIsEqualForEqualInputsAndChangesWithAnyQuantity(
      @ForAll("inputs") RatingInput in, @ForAll @IntRange(min = 0, max = 3) int which, @ForAll boolean storage) {
    var copy = new RatingInput(in.periodFrom(), in.periodTo(), in.segments().reversed());
    assertThat(InputsHash.of(copy)).isEqualTo(InputsHash.of(in));

    int i = which % in.segments().size();
    String meter = storage ? "storage_mb_hours" : "api_calls";
    var changed = new ArrayList<>(in.segments());
    var s = changed.get(i);
    var usage = new java.util.HashMap<>(s.usage());
    usage.merge(meter, 1L, Long::sum);
    changed.set(i, new SegmentInput(s.segmentId(), s.plan(), s.from(), s.to(), usage));
    assertThat(InputsHash.of(new RatingInput(in.periodFrom(), in.periodTo(), changed))).isNotEqualTo(InputsHash.of(in));
  }
}
