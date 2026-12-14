package io.github.samiba10.billing.rating;

import io.github.samiba10.billing.shared.Hashing;
import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;

/**
 * A fingerprint of everything a rating depends on: period, segments, plan versions and usage totals.
 * Plan versions are immutable (a correction is a new version), so the version id stands for its prices.
 * Equal inputs give equal hashes whatever the order of segments or of usage map entries.
 */
public final class InputsHash {

  private InputsHash() {}

  /** sha256 hex of the canonical form. */
  public static String of(RatingInput input) {
    return Hashing.sha256Hex(canonical(input));
  }

  static String canonical(RatingInput input) {
    var sb = new StringBuilder("period=").append(input.periodFrom()).append('/').append(input.periodTo());
    input.segments().stream()
        .sorted(Comparator.comparing(SegmentInput::from).thenComparingLong(SegmentInput::segmentId))
        .forEach(s -> {
          sb.append("\nsegment=").append(s.segmentId())
              .append(";plan=").append(s.plan().id()).append(':').append(s.plan().planCode())
              .append(":v").append(s.plan().version())
              .append(";range=").append(s.from()).append('/').append(s.to())
              .append(";usage=");
          for (Map.Entry<String, Long> e : new TreeMap<>(s.usage()).entrySet()) {
            sb.append(e.getKey()).append('=').append(e.getValue()).append(',');
          }
        });
    return sb.toString();
  }
}
