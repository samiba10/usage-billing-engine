package io.github.samiba10.billing.rating;

import static io.github.samiba10.billing.rating.RatingFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.samiba10.billing.catalog.PlanVersionView;
import io.github.samiba10.billing.catalog.PriceType;
import io.github.samiba10.billing.catalog.TierView;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Worked examples: the numbers in docs/rating.md come from here. */
class RatingEngineTest {

  /** One price of the given type on api_calls, rated for a full period with {@code quantity} calls. */
  private static RatedLine line(PriceType type, long quantity) {
    var price = switch (type) {
      case TIERED, VOLUME -> usagePrice(20, type, "api_calls", 0, 0, PRO_TIERS);
      case PACKAGE -> usagePrice(20, type, "api_calls", 2_000_000, 1000, List.of());
      case PER_UNIT -> usagePrice(20, type, "api_calls", 400, 0, List.of());
      case FLAT -> throw new IllegalArgumentException();
    };
    var lines = RatingEngine.rate(input(fullPeriod(1, plan(price), Map.of("api_calls", quantity))));
    assertThat(lines).hasSize(1);
    return lines.get(0);
  }

  private static RatedLine flat(long amountMicros, Duration segment, Duration period) {
    var from = PERIOD_FROM;
    var in = new RatingInput(from, from.plus(period),
        List.of(new SegmentInput(1, plan(flatPrice(10, amountMicros)), from, from.plus(segment), Map.of())));
    return RatingEngine.rate(in).get(0);
  }

  private static Duration days(long n) {
    return Duration.ofDays(n);
  }

  @Test
  void tieredIsGraduated() {
    // 1,000 free + 9,000 x 1,000µ + 5,000 x 500µ = 11,500,000µ
    var l = line(PriceType.TIERED, 15_000);
    assertEquals(1150, l.amountMinor());
    assertEquals("0-999 x 1000 @ 0µ; 1000-9999 x 9000 @ 1000µ; 10000+ x 5000 @ 500µ", l.explanation());
    assertEquals(15_000, l.quantity());
    assertEquals("api_calls", l.meterCode());
  }

  @Test
  void volumePricesAllUnitsAtTheTierTheTotalLandsIn() {
    var l = line(PriceType.VOLUME, 15_000);
    assertEquals(750, l.amountMinor()); // 15,000 x 500µ
    assertEquals("15000 x 500µ (tier 10000+)", l.explanation());
  }

  @Test
  void packageRoundsUpToWholeBlocks() {
    var l = line(PriceType.PACKAGE, 2_500);
    assertEquals(600, l.amountMinor()); // ceil(2,500 / 1,000) = 3 x 2,000,000µ
    assertEquals("3 x 1000-unit package @ 2000000µ (2500 units)", l.explanation());
    assertEquals(0, line(PriceType.PACKAGE, 0).amountMinor());
    assertEquals(200, line(PriceType.PACKAGE, 1).amountMinor());
    assertEquals(200, line(PriceType.PACKAGE, 1000).amountMinor());
  }

  @Test
  void perUnitIsQuantityTimesPrice() {
    var l = line(PriceType.PER_UNIT, 12_345);
    assertEquals(494, l.amountMinor()); // 12,345 x 400µ = 4,938,000µ = 493.8 -> 494
    assertEquals("12345 x 400µ", l.explanation());
  }

  @Test
  void flatFeeIsProratedBySeconds() {
    var tenDays = flat(49_000_000, days(10), days(30));
    assertEquals(1633, tenDays.amountMinor()); // 4900 x 10/30
    assertEquals("4900¢ x 864000s / 2592000s", tenDays.explanation());
    assertEquals(4900, flat(49_000_000, days(30), days(30)).amountMinor());
    assertEquals(PriceType.FLAT, flat(49_000_000, days(30), days(30)).type());
  }

  @Test
  void flatFeeIsTakenInCentsThenProratedAndRoundedOnce() {
    // feeMinor = microsToMinor(fee) first (plan rule): 5,000µ -> 1 cent; half the period -> 0.5 -> 1
    assertEquals(1, flat(5_000, days(15), days(30)).amountMinor());
    // 15,000µ -> 2 cents; a third of the period -> 0.67 -> 1
    assertEquals(1, flat(15_000, days(10), days(30)).amountMinor());
    // 4900 x 1/30 = 163.33 -> 163; 4900 x 1s / 30d -> 0
    assertEquals(163, flat(49_000_000, days(1), days(30)).amountMinor());
    assertEquals(0, flat(49_000_000, Duration.ofSeconds(1), days(30)).amountMinor());
  }

  @Test
  void usageLineIsRoundedOnceNotPerTier() {
    // two tiers of half a cent each: 5,000µ + 5,000µ = 10,000µ = 1 cent. Rounding each tier first would give 2.
    var tiers = List.of(new TierView(0, 1L, 5_000, 0), new TierView(1, null, 5_000, 0));
    var price = usagePrice(20, PriceType.TIERED, "api_calls", 0, 0, tiers);
    assertEquals(1, RatingEngine.rate(input(fullPeriod(1, plan(price), Map.of("api_calls", 2L)))).get(0).amountMinor());
  }

  @Test
  void overflowThrowsInsteadOfWrapping() {
    var price = usagePrice(20, PriceType.PER_UNIT, "api_calls", Long.MAX_VALUE / 2, 0, List.of());
    var in = input(fullPeriod(1, plan(price), Map.of("api_calls", 3L)));
    assertThrows(ArithmeticException.class, () -> RatingEngine.rate(in));
  }

  @Test
  void tiersRestartPerSegment() {
    var mid = PERIOD_FROM.plus(days(15));
    var in = new RatingInput(PERIOD_FROM, PERIOD_TO, List.of(
        new SegmentInput(1, pro(), PERIOD_FROM, mid, Map.of("api_calls", 12_000L)),
        new SegmentInput(2, pro(), mid, PERIOD_TO, Map.of("api_calls", 12_000L))));
    // each: 9,000 x 1,000µ + 2,000 x 500µ = 10,000,000µ = 1000 cents (one 24,000-call line would be 1600)
    List<Long> tiered = RatingEngine.rate(in).stream()
        .filter(l -> l.type() == PriceType.TIERED).map(RatedLine::amountMinor).toList();
    assertEquals(List.of(1000L, 1000L), tiered);
  }

  @Test
  void proPlanForAFullPeriod() {
    var lines = RatingEngine.rate(input(fullPeriod(7, pro(), Map.of("api_calls", 15_000L))));
    assertThat(lines).containsExactly(
        new RatedLine(7, 10, PriceType.FLAT, null, 2_592_000, 4900, "4900¢ x 2592000s / 2592000s"),
        new RatedLine(7, 11, PriceType.TIERED, "api_calls", 15_000, 1150,
            "0-999 x 1000 @ 0µ; 1000-9999 x 9000 @ 1000µ; 10000+ x 5000 @ 500µ"));
  }

  @Test
  void pricedMeterWithoutUsageIsAZeroLine() {
    var lines = RatingEngine.rate(input(fullPeriod(1, pro(), Map.of())));
    assertThat(lines).extracting(RatedLine::type, RatedLine::quantity, RatedLine::amountMinor)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(PriceType.FLAT, 2_592_000L, 4900L),
            org.assertj.core.groups.Tuple.tuple(PriceType.TIERED, 0L, 0L));
  }

  @Test
  void usageWithoutAPriceProducesNoLine() {
    var lines = RatingEngine.rate(input(fullPeriod(1, pro(), Map.of("api_calls", 10L, "storage_mb_hours", 99L))));
    assertThat(lines).extracting(RatedLine::meterCode).containsExactly(null, "api_calls");
  }

  @Test
  void tierFlatFeesAreChargedForEveryTierReached() {
    var tiers = List.of(new TierView(0, 100L, 10, 1_000_000), new TierView(100, null, 5, 2_000_000));
    var price = usagePrice(20, PriceType.TIERED, "api_calls", 0, 0, tiers);
    // reaches tier 1 only: 50 x 10µ + 1,000,000µ = 1,000,500µ -> 100 cents
    assertEquals(100, RatingEngine.rate(input(fullPeriod(1, plan(price), Map.of("api_calls", 50L)))).get(0).amountMinor());
    // reaches both: 100 x 10 + 50 x 5 + 1,000,000 + 2,000,000 = 3,001,250µ -> 300 cents
    var both = RatingEngine.rate(input(fullPeriod(1, plan(price), Map.of("api_calls", 150L)))).get(0);
    assertEquals(300, both.amountMinor());
    assertEquals("0-99 x 100 @ 10µ + 1000000µ; 100+ x 50 @ 5µ + 2000000µ", both.explanation());
    // nothing used: no tier reached, nothing charged
    assertEquals(0, RatingEngine.rate(input(fullPeriod(1, plan(price), Map.of()))).get(0).amountMinor());
  }

  @Test
  void volumeAtZeroUsesTheFirstTierAndItsFlatFee() {
    var tiers = List.of(new TierView(0, 100L, 10, 1_000_000), new TierView(100, null, 5, 2_000_000));
    var price = usagePrice(20, PriceType.VOLUME, "api_calls", 0, 0, tiers);
    assertEquals(100, RatingEngine.rate(input(fullPeriod(1, plan(price), Map.of()))).get(0).amountMinor());
    // exactly at a tier boundary: 100 is in [100, inf)
    var at = RatingEngine.rate(input(fullPeriod(1, plan(price), Map.of("api_calls", 100L)))).get(0);
    assertEquals(200, at.amountMinor()); // 100 x 5µ + 2,000,000µ = 2,000,500µ = 200.05 cents -> 200
  }

  @Test
  void linesAreOrderedBySegmentStartThenPriceId() {
    var mid = PERIOD_FROM.plus(days(10));
    PlanVersionView reversed = plan(
        usagePrice(30, PriceType.PER_UNIT, "api_calls", 400, 0, List.of()), flatPrice(5, 1_000_000));
    var in = new RatingInput(PERIOD_FROM, PERIOD_TO, List.of(
        new SegmentInput(2, reversed, mid, PERIOD_TO, Map.of()),
        new SegmentInput(1, reversed, PERIOD_FROM, mid, Map.of())));
    assertThat(RatingEngine.rate(in)).extracting(RatedLine::segmentId, RatedLine::priceId)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(1L, 5L), org.assertj.core.groups.Tuple.tuple(1L, 30L),
            org.assertj.core.groups.Tuple.tuple(2L, 5L), org.assertj.core.groups.Tuple.tuple(2L, 30L));
  }

  @Test
  void segmentMustLieInsideThePeriod() {
    var in = new RatingInput(PERIOD_FROM, PERIOD_TO,
        List.of(new SegmentInput(1, pro(), PERIOD_FROM.minusSeconds(1), PERIOD_TO, Map.of())));
    assertThrows(IllegalArgumentException.class, () -> RatingEngine.rate(in));
  }

  @Test
  void negativeUsageIsRefused() {
    var in = input(fullPeriod(1, pro(), Map.of("api_calls", -1L)));
    assertThrows(IllegalArgumentException.class, () -> RatingEngine.rate(in));
  }

  @Test
  void inputsHashIsStableAndSensitive() {
    var a = input(fullPeriod(1, pro(), Map.of("api_calls", 15_000L)));
    var same = input(fullPeriod(1, pro(), Map.of("api_calls", 15_000L)));
    var more = input(fullPeriod(1, pro(), Map.of("api_calls", 15_001L)));
    assertThat(InputsHash.of(a)).hasSize(64).isEqualTo(InputsHash.of(same)).isNotEqualTo(InputsHash.of(more));
  }
}
