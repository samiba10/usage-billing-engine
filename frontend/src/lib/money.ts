/**
 * Money as the API sends it: integer cents for amounts, integer micro-dollars for unit prices.
 * Formatting uses integer arithmetic and string padding only: no floating-point division, so 400µ is
 * exactly `$0.0004` and an amount too large to hold exactly is refused rather than rounded.
 */

const CENTS_PER_DOLLAR = 100;
const MICROS_PER_DOLLAR = 1_000_000;

/** `1234567` -> `1,234,567`. */
export function groupThousands(digits: string): string {
  return digits.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
}

function requireExact(value: number, what: string): void {
  if (!Number.isSafeInteger(value)) {
    throw new RangeError(`${what} ${value} cannot be shown exactly`);
  }
}

function split(value: number, unit: number): { sign: string; whole: string; fraction: number } {
  const abs = Math.abs(value);
  return { sign: value < 0 ? '-' : '', whole: groupThousands(String(Math.trunc(abs / unit))), fraction: abs % unit };
}

/** Integer cents -> `$1,234.56`, `-$0.60`. Throws `RangeError` beyond `Number.MAX_SAFE_INTEGER`. */
export function formatCents(cents: number): string {
  requireExact(cents, 'Amount');
  const { sign, whole, fraction } = split(cents, CENTS_PER_DOLLAR);
  return `${sign}$${whole}.${String(fraction).padStart(2, '0')}`;
}

/**
 * Integer micro-dollars -> dollars with as many decimals as needed (at least 2, at most 6):
 * 400 -> `$0.0004`, 1,000 -> `$0.001`, 49,000,000 -> `$49.00`.
 */
export function formatMicros(micros: number): string {
  requireExact(micros, 'Price');
  const { sign, whole, fraction } = split(micros, MICROS_PER_DOLLAR);
  const decimals = String(fraction).padStart(6, '0').replace(/0+$/, '').padEnd(2, '0');
  return `${sign}$${whole}.${decimals}`;
}

/** Like {@link formatCents}, with `+` on positive amounts: how an adjustment reads next to its invoice. */
export function formatSignedCents(cents: number): string {
  return cents > 0 ? `+${formatCents(cents)}` : formatCents(cents);
}

/** Exact sum of integer cents; throws `RangeError` instead of losing precision. */
export function sumCents(amounts: number[]): number {
  let total = 0;
  for (const amount of amounts) {
    requireExact(amount, 'Amount');
    total += amount;
    requireExact(total, 'Total');
  }
  return total;
}

const DOLLARS = /^\$?(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d+))?$/;

/**
 * What an admin types -> integer micro-dollars, without floating point: `0.0004` -> 400, `1,234.5` ->
 * 1,234,500,000. Accepts an optional `$` and comma grouping; refuses negatives, exponents and more than
 * 6 decimals (finer than a micro-dollar), so a price is never silently rounded.
 */
export function parseDollarsToMicros(text: string): number {
  const match = DOLLARS.exec(text.trim());
  if (!match) throw new Error('Enter dollars like 49, 0.29 or 0.0004');
  const [, whole = '', fraction = ''] = match;
  if (fraction.length > 6) throw new Error('At most 6 decimals (one micro-dollar)');
  const micros = Number(whole.replaceAll(',', '') + fraction.padEnd(6, '0'));
  if (!Number.isSafeInteger(micros)) throw new Error('Too large to hold exactly');
  return micros;
}
