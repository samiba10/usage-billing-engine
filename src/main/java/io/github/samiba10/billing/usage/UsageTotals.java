package io.github.samiba10.billing.usage;

import java.util.Map;

/** Usage of one customer in a range: per meter its SUM or MAX (by the meter's aggregation), and the event count. */
public record UsageTotals(Map<String, Long> byMeter, long eventCount) {

  public UsageTotals {
    byMeter = Map.copyOf(byMeter);
  }
}
