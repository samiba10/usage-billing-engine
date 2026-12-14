package io.github.samiba10.billing.customers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class BillingCalendarTest {

  private static Instant at(String iso) {
    return Instant.parse(iso);
  }

  @Test
  void anchorBeyondMonthEndClampsToLastDay() {
    assertEquals(new Period(at("2027-01-31T10:00:00Z"), at("2027-02-28T10:00:00Z")),
        BillingCalendar.periodStarting(at("2027-01-31T10:00:00Z"), 31));
    assertEquals(at("2027-03-31T10:00:00Z"), BillingCalendar.periodStarting(at("2027-02-28T10:00:00Z"), 31).to());
    assertEquals(at("2028-02-29T10:00:00Z"), BillingCalendar.periodStarting(at("2028-01-31T10:00:00Z"), 31).to());
    assertEquals(at("2027-02-15T00:00:00Z"), BillingCalendar.periodStarting(at("2027-01-15T00:00:00Z"), 15).to());
  }

  @Test
  void anchorThirtyInFebruaryAndBack() {
    assertEquals(at("2027-02-28T08:30:00Z"), BillingCalendar.periodStarting(at("2027-01-30T08:30:00Z"), 30).to());
    assertEquals(at("2027-03-30T08:30:00Z"), BillingCalendar.periodStarting(at("2027-02-28T08:30:00Z"), 30).to());
  }

  @Test
  void decemberRollsIntoNextYear() {
    assertEquals(at("2027-01-31T23:59:59Z"), BillingCalendar.periodStarting(at("2026-12-31T23:59:59Z"), 31).to());
  }

  @Test
  void consecutivePeriodsTouch() {
    var first = BillingCalendar.periodStarting(at("2027-01-31T10:00:00Z"), 31);
    var second = BillingCalendar.periodStarting(first.to(), 31);
    var third = BillingCalendar.periodStarting(second.to(), 31);
    assertEquals(at("2027-02-28T10:00:00Z"), second.from());
    assertEquals(at("2027-03-31T10:00:00Z"), second.to());
    assertEquals(at("2027-04-30T10:00:00Z"), third.to());
  }

  @Test
  void periodIsHalfOpen() {
    var p = new Period(at("2027-01-15T00:00:00Z"), at("2027-02-15T00:00:00Z"));
    assertEquals(true, p.contains(at("2027-01-15T00:00:00Z")));
    assertEquals(false, p.contains(at("2027-02-15T00:00:00Z")));
    assertThrows(IllegalArgumentException.class, () -> new Period(p.to(), p.from()));
  }

  @Test
  void anchorDayMustBeOneToThirtyOne() {
    assertThrows(IllegalArgumentException.class, () -> BillingCalendar.periodStarting(at("2027-01-15T00:00:00Z"), 0));
    assertThrows(IllegalArgumentException.class, () -> BillingCalendar.periodStarting(at("2027-01-15T00:00:00Z"), 32));
  }
}
