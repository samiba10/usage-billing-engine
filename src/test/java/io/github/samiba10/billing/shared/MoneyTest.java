package io.github.samiba10.billing.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class MoneyTest {

  @Test
  void roundsHalfAwayFromZero() {
    assertEquals(1, Money.microsToMinor(5_000));
    assertEquals(0, Money.microsToMinor(4_999));
    assertEquals(-1, Money.microsToMinor(-5_000));
    assertEquals(2, Money.microsToMinor(15_000));
    assertEquals(1150, Money.microsToMinor(11_500_000));
  }

  @Test
  void divRounds() {
    assertEquals(1633, Money.divRoundHalfAway(4900L * 10, 30));
    assertEquals(1634, Money.divRoundHalfAway(4901L * 10, 30));
  }

  @Test
  void overflowThrows() {
    assertThrows(ArithmeticException.class, () -> Money.mul(Long.MAX_VALUE, 2));
  }

  // Edge cases beyond the plan's examples

  @Test
  void negativeHalvesRoundAwayFromZero() {
    assertEquals(-2, Money.microsToMinor(-15_000));
    assertEquals(0, Money.microsToMinor(-4_999));
    assertEquals(-3, Money.divRoundHalfAway(-5, 2));
  }

  @Test
  void largestValuesDoNotOverflowWhileRounding() {
    assertEquals(Long.MAX_VALUE, Money.divRoundHalfAway(Long.MAX_VALUE, 1));
    // remainder close to a huge denominator: (MAX - 1) / MAX = 0.99.. -> 1
    assertEquals(1, Money.divRoundHalfAway(Long.MAX_VALUE - 1, Long.MAX_VALUE));
    assertThrows(ArithmeticException.class, () -> Money.microsToMinor(Long.MIN_VALUE));
  }

  @Test
  void denominatorMustBePositive() {
    assertThrows(IllegalArgumentException.class, () -> Money.divRoundHalfAway(10, 0));
    assertThrows(IllegalArgumentException.class, () -> Money.divRoundHalfAway(10, -3));
  }

  @Test
  void microsPerMinorIsTenThousand() {
    assertEquals(10_000L, Money.MICROS_PER_MINOR);
  }
}
