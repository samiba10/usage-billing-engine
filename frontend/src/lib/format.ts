import { groupThousands } from './money';

/** A quantity in a meter's base unit: `15000` -> `15,000`. */
export function formatQuantity(quantity: number): string {
  const sign = quantity < 0 ? '-' : '';
  return sign + groupThousands(String(Math.abs(quantity)));
}

/** An API instant (UTC) -> `2027-01-01 00:00`. The UI always shows UTC, like billing. */
export function formatInstant(iso: string): string {
  return iso.slice(0, 16).replace('T', ' ');
}

/** A difference: `1000` -> `+1,000`, `-5` -> `-5`, `0` -> `0`. */
export function formatSignedQuantity(quantity: number): string {
  return quantity > 0 ? `+${formatQuantity(quantity)}` : formatQuantity(quantity);
}

/** An API instant -> its UTC date, `2027-01-01`. */
export function formatDate(iso: string): string {
  return iso.slice(0, 10);
}

const QUANTITY = /^(\d{1,3}(?:,\d{3})+|\d+)$/;

/** A whole quantity an admin types (`1,000` or `1000`) -> its number; refuses fractions and negatives. */
export function parseQuantity(text: string): number {
  const match = QUANTITY.exec(text.trim());
  if (!match) throw new Error('Enter a whole number like 1,000');
  const [, digits = ''] = match;
  const quantity = Number(digits.replaceAll(',', ''));
  if (!Number.isSafeInteger(quantity)) throw new Error('Too large to hold exactly');
  return quantity;
}
