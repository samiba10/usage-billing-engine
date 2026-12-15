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
