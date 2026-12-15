import { intBetween, rng } from './random.ts';

/** What `POST /v1/events` takes for one event. */
export interface EventInput {
  eventId: string;
  customerRef: string;
  meterCode: string;
  quantity: number;
  occurredAt: string;
}

export const DAY_MS = 86_400_000;
const HOUR_MS = 3_600_000;

/** How busy an hour of the day is (UTC): a working-day bell peaking at 15:00, never zero at night. */
export function hourlyWeight(hourUtc: number): number {
  const distance = hourUtc - 15;
  return 0.5 + 2.5 * Math.exp(-(distance * distance) / (2 * 3 * 3));
}

const WEIGHTS = Array.from({ length: 24 }, (_, h) => hourlyWeight(h));
const TOTAL_WEIGHT = WEIGHTS.reduce((a, b) => a + b, 0);

function sampleHour(r: () => number): number {
  let x = r() * TOTAL_WEIGHT;
  for (let h = 0; h < 24; h++) {
    x -= WEIGHTS[h]!;
    if (x < 0) return h;
  }
  return 23;
}

/** Burst days carry this many times the usual traffic (a launch, a batch job, a bad retry loop). */
const BURST_FACTOR = 5;

export interface GenerateOptions {
  customerRef: string;
  meter: string;
  /** Whole UTC days from `from` (inclusive) to `to` (exclusive). */
  from: Date;
  to: Date;
  /** Average events per ordinary day; each day varies by +/-20%. */
  perDay: number;
  seed: number;
  /** Day indices (0 = the day of `from`) with BURST_FACTOR x the traffic. */
  burstDays?: number[];
  /** Quantities are integers in [1, maxQuantity]; default 50. */
  maxQuantity?: number;
}

/**
 * One customer's events on one meter, in time order, with ids `<customerRef>-<meter>-<n>` (n from 0).
 * Deterministic for the same options.
 */
export function generateEvents(o: GenerateOptions): EventInput[] {
  const r = rng(o.seed);
  const bursts = new Set(o.burstDays ?? []);
  const maxQuantity = o.maxQuantity ?? 50;
  const days = Math.round((o.to.getTime() - o.from.getTime()) / DAY_MS);
  const events: EventInput[] = [];
  for (let day = 0; day < days; day++) {
    const factor = (bursts.has(day) ? BURST_FACTOR : 1) * (0.8 + 0.4 * r());
    const count = Math.round(o.perDay * factor);
    const dayStart = o.from.getTime() + day * DAY_MS;
    const times = Array.from({ length: count }, () => dayStart + sampleHour(r) * HOUR_MS + Math.floor(r() * HOUR_MS)).sort(
      (a, b) => a - b,
    );
    for (const t of times) {
      events.push({
        eventId: `${o.customerRef}-${o.meter}-${events.length}`,
        customerRef: o.customerRef,
        meterCode: o.meter,
        quantity: intBetween(r, 1, maxQuantity),
        occurredAt: new Date(t).toISOString(),
      });
    }
  }
  return events;
}
