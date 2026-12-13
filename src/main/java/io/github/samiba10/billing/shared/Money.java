package io.github.samiba10.billing.shared;

/**
 * Exact integer money arithmetic.
 *
 * <ul>
 *   <li>Amounts are {@code long} minor units (cents): {@code ...Minor}.
 *   <li>Unit prices are {@code long} micro-dollars: {@code ...Micros} (1 USD = 1,000,000; 1 cent = 10,000).
 *   <li>One rounding rule: half away from zero, applied once per line ({@link #microsToMinor}).
 *   <li>Overflow throws {@link ArithmeticException} (mapped to 422 {@code amount_overflow}); it never wraps.
 * </ul>
 */
public final class Money {

  public static final long MICROS_PER_MINOR = 10_000L;

  private Money() {}

  /** Micro-dollars to cents, rounded half away from zero: 5,000 -> 1, 4,999 -> 0, -5,000 -> -1. */
  public static long microsToMinor(long micros) {
    return divRoundHalfAway(micros, MICROS_PER_MINOR);
  }

  /**
   * {@code numerator / denominator}, rounded half away from zero, without overflow in the rounding step.
   *
   * @throws IllegalArgumentException if {@code denominator <= 0}
   * @throws ArithmeticException if {@code numerator == Long.MIN_VALUE}
   */
  public static long divRoundHalfAway(long numerator, long denominator) {
    if (denominator <= 0) {
      throw new IllegalArgumentException("denominator must be > 0, was " + denominator);
    }
    long magnitude = Math.absExact(numerator);
    long quotient = magnitude / denominator;
    long remainder = magnitude % denominator;
    if (remainder >= denominator - remainder) { // remainder >= denominator / 2, without 2 * remainder overflowing
      quotient++;
    }
    return numerator < 0 ? -quotient : quotient;
  }

  /** {@code a * b}; throws {@link ArithmeticException} on overflow. */
  public static long mul(long a, long b) {
    return Math.multiplyExact(a, b);
  }
}
