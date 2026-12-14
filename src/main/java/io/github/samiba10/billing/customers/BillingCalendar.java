package io.github.samiba10.billing.customers;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;

/**
 * Anniversary billing in UTC. A period runs one month from its start; it ends on the anchor day of the next
 * month at the start's time of day, clamped to that month's last day (Jan 31 -> Feb 28 -> Mar 31).
 */
public final class BillingCalendar {

  private BillingCalendar() {}

  /** The period that begins at {@code start}; the next one begins at its {@code to()}. */
  public static Period periodStarting(Instant start, int anchorDay) {
    if (anchorDay < 1 || anchorDay > 31) {
      throw new IllegalArgumentException("anchor day must be 1..31, was " + anchorDay);
    }
    var startUtc = start.atZone(ZoneOffset.UTC);
    YearMonth next = YearMonth.from(startUtc).plusMonths(1);
    int day = Math.min(anchorDay, next.lengthOfMonth());
    Instant end = next.atDay(day).atTime(startUtc.toLocalTime()).toInstant(ZoneOffset.UTC);
    return new Period(start, end);
  }

  /** The anchor day of a subscription that starts at {@code start}: its day of month in UTC. */
  public static int anchorDayOf(Instant start) {
    return start.atZone(ZoneOffset.UTC).getDayOfMonth();
  }
}
