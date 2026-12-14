package io.github.samiba10.billing.rating;

import io.github.samiba10.billing.catalog.PriceView;
import io.github.samiba10.billing.catalog.TierView;
import io.github.samiba10.billing.shared.Money;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.StringJoiner;

/**
 * Prices segments. Pure and deterministic: the same input always gives the same lines, ordered by segment
 * start, then price id. Usage lines are summed exactly in micro-dollars and rounded to cents once; FLAT
 * fees are prorated by seconds and rounded once. Tiers restart in every segment (ADR-7). Overflow throws
 * {@link ArithmeticException}, never wraps.
 */
public final class RatingEngine {

  private RatingEngine() {}

  public static List<RatedLine> rate(RatingInput input) {
    long periodSeconds = seconds(input.periodFrom(), input.periodTo(), "period");
    var segments = input.segments().stream()
        .sorted(Comparator.comparing(SegmentInput::from).thenComparingLong(SegmentInput::segmentId))
        .toList();
    var lines = new ArrayList<RatedLine>();
    for (var segment : segments) {
      if (segment.from().isBefore(input.periodFrom()) || segment.to().isAfter(input.periodTo())) {
        throw new IllegalArgumentException("segment " + segment.segmentId() + " is outside the period");
      }
      long segmentSeconds = seconds(segment.from(), segment.to(), "segment " + segment.segmentId());
      var prices = segment.plan().prices().stream().sorted(Comparator.comparingLong(PriceView::id)).toList();
      for (var price : prices) {
        lines.add(switch (price.type()) {
          case FLAT -> flat(segment.segmentId(), price, segmentSeconds, periodSeconds);
          case PER_UNIT, TIERED, VOLUME, PACKAGE -> usage(segment, price);
        });
      }
    }
    return List.copyOf(lines);
  }

  private static long seconds(java.time.Instant from, java.time.Instant to, String what) {
    long s = Duration.between(from, to).toSeconds();
    if (s <= 0) {
      throw new IllegalArgumentException(what + " must have from < to");
    }
    return s;
  }

  private static RatedLine flat(long segmentId, PriceView price, long segmentSeconds, long periodSeconds) {
    long feeMinor = Money.microsToMinor(price.amountMicros());
    long amount = Money.divRoundHalfAway(Money.mul(feeMinor, segmentSeconds), periodSeconds);
    String explanation = feeMinor + "¢ x " + segmentSeconds + "s / " + periodSeconds + "s";
    return new RatedLine(segmentId, price.id(), price.type(), null, segmentSeconds, amount, explanation);
  }

  private static RatedLine usage(SegmentInput segment, PriceView price) {
    long q = segment.usage().getOrDefault(price.meterCode(), 0L);
    if (q < 0) {
      throw new IllegalArgumentException("negative usage for " + price.meterCode());
    }
    Priced priced = switch (price.type()) {
      case PER_UNIT -> new Priced(Money.mul(q, price.amountMicros()), q + " x " + price.amountMicros() + "µ");
      case TIERED -> graduated(q, price.tiers());
      case VOLUME -> volume(q, price.tiers());
      case PACKAGE -> packaged(q, price);
      case FLAT -> throw new IllegalStateException("FLAT is not a usage price");
    };
    return new RatedLine(segment.segmentId(), price.id(), price.type(), price.meterCode(), q,
        Money.microsToMinor(priced.micros()), priced.explanation());
  }

  private record Priced(long micros, String explanation) {}

  /** Each unit at the price of the tier it falls in, plus the flat fee of every tier reached. */
  private static Priced graduated(long q, List<TierView> tiers) {
    long micros = 0;
    var text = new StringJoiner("; ");
    for (var tier : tiers) {
      long upper = tier.toQty() == null ? q : Math.min(q, tier.toQty());
      long units = upper - tier.fromQty();
      if (units <= 0) {
        continue;
      }
      micros = Math.addExact(micros, Money.mul(units, tier.unitPriceMicros()));
      micros = Math.addExact(micros, tier.flatFeeMicros());
      text.add(range(tier) + " x " + units + " @ " + tier.unitPriceMicros() + "µ" + fee(tier));
    }
    return new Priced(micros, q == 0 ? "0 units" : text.toString());
  }

  /** Every unit at the price of the tier the total lands in, plus that tier's flat fee. */
  private static Priced volume(long q, List<TierView> tiers) {
    var tier = tiers.stream()
        .filter(t -> t.fromQty() <= q && (t.toQty() == null || q < t.toQty()))
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("no tier contains " + q));
    long micros = Math.addExact(Money.mul(q, tier.unitPriceMicros()), tier.flatFeeMicros());
    return new Priced(micros, q + " x " + tier.unitPriceMicros() + "µ" + fee(tier) + " (tier " + range(tier) + ")");
  }

  /** Whole blocks of {@code packageSize}, rounded up. */
  private static Priced packaged(long q, PriceView price) {
    long size = price.packageSize();
    if (size <= 0) {
      throw new IllegalStateException("package size must be > 0");
    }
    long blocks = q / size + (q % size == 0 ? 0 : 1);
    return new Priced(Money.mul(blocks, price.amountMicros()),
        blocks + " x " + size + "-unit package @ " + price.amountMicros() + "µ (" + q + " units)");
  }

  private static String range(TierView tier) {
    return tier.toQty() == null ? tier.fromQty() + "+" : tier.fromQty() + "-" + (tier.toQty() - 1);
  }

  private static String fee(TierView tier) {
    return tier.flatFeeMicros() == 0 ? "" : " + " + tier.flatFeeMicros() + "µ";
  }
}
