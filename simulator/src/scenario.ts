import { intBetween, mix, pick, rng } from './random.ts';
import { DAY_MS, generateEvents, type EventInput } from './usage.ts';

export type PlanCode = 'pro' | 'basic' | 'team';

export interface MeterDef {
  code: string;
  unit: string;
  aggregation: 'SUM' | 'MAX';
}

/** A price as `POST /v1/plans/{code}/versions` takes it: integer micro-dollars. */
export interface PriceDef {
  type: 'FLAT' | 'PER_UNIT' | 'TIERED';
  meterCode?: string;
  amountMicros?: number;
  tiers?: { fromQty: number; toQty: number | null; unitPriceMicros: number }[];
}

export interface PlanDef {
  code: PlanCode;
  name: string;
  prices: PriceDef[];
}

export interface SimCustomer {
  ref: string;
  name: string;
  plan: PlanCode;
  /** A move to another plan at `at`, inside the open period. */
  planChange?: { to: PlanCode; at: Date };
}

export interface Scenario {
  seed: number;
  /** Subscriptions start here: `days` before `end`, UTC midnight. */
  start: Date;
  /** Today at 00:00 UTC; history events stop before it, so a run on the same day repeats exactly. */
  end: Date;
  /** Prices take effect a day before the subscriptions start. */
  versionFrom: Date;
  firstPeriodEnd: Date;
  /** Start of the last period that began before `end`: plan changes land after it. */
  openPeriodStart: Date;
  meters: MeterDef[];
  plans: PlanDef[];
  customers: SimCustomer[];
  /** All history events, oldest first, in batches of at most 1,000. */
  batches: EventInput[][];
  /** Copies of some batches, sent again after the history: every event in them must come back DUPLICATE. */
  resend: EventInput[][];
  /** Events dated in the first period, sent after it is invoiced: a re-rate bills them as adjustments. */
  lateEvents: EventInput[];
}

export const METERS: MeterDef[] = [
  { code: 'api_calls', unit: 'call', aggregation: 'SUM' },
  { code: 'seats', unit: 'seat', aggregation: 'MAX' },
];

/** `pro` and `basic` are the plans of the billing-core test fixtures; `team` adds seats (a MAX meter). */
export const PLANS: PlanDef[] = [
  {
    code: 'pro',
    name: 'Pro',
    prices: [
      { type: 'FLAT', amountMicros: 49_000_000 },
      {
        type: 'TIERED',
        meterCode: 'api_calls',
        tiers: [
          { fromQty: 0, toQty: 1000, unitPriceMicros: 0 },
          { fromQty: 1000, toQty: 10000, unitPriceMicros: 1000 },
          { fromQty: 10000, toQty: null, unitPriceMicros: 500 },
        ],
      },
    ],
  },
  {
    code: 'basic',
    name: 'Basic',
    prices: [
      { type: 'FLAT', amountMicros: 19_000_000 },
      {
        type: 'TIERED',
        meterCode: 'api_calls',
        tiers: [
          { fromQty: 0, toQty: 500, unitPriceMicros: 0 },
          { fromQty: 500, toQty: null, unitPriceMicros: 2000 },
        ],
      },
    ],
  },
  {
    code: 'team',
    name: 'Team',
    prices: [
      { type: 'PER_UNIT', meterCode: 'seats', amountMicros: 10_000_000 },
      { type: 'PER_UNIT', meterCode: 'api_calls', amountMicros: 800 },
    ],
  },
];

const BATCH_SIZE = 1000;
/** Average events per customer per day. */
const API_CALLS_PER_DAY = 60;
const SEAT_READINGS_PER_DAY = 2;
/** The server's default grace window: a period is invoiced only after `to + grace`. */
const GRACE_MS = DAY_MS;

function utcMidnight(d: Date): Date {
  return new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate()));
}

function addMonthsClamped(start: Date, months: number): Date {
  const y = start.getUTCFullYear();
  const m = start.getUTCMonth() + months;
  const lastDay = new Date(Date.UTC(y, m + 1, 0)).getUTCDate();
  return new Date(Date.UTC(y, m, Math.min(start.getUTCDate(), lastDay), start.getUTCHours(), start.getUTCMinutes()));
}

/**
 * Anniversary period boundaries from `start` (anchor day clamped to short months, like the server's
 * billing calendar), up to and including the first one after `until`.
 */
export function anniversaries(start: Date, until: Date): Date[] {
  const out = [start];
  for (let i = 1; out.at(-1)!.getTime() <= until.getTime(); i++) out.push(addMonthsClamped(start, i));
  return out;
}

function planFor(r: () => number): PlanCode {
  const x = r();
  return x < 0.5 ? 'pro' : x < 0.8 ? 'basic' : 'team';
}

/** Everything a run sends, decided up front from the seed and today's date. */
export function buildScenario(o: { customers: number; days: number; seed: number; now: Date }): Scenario {
  const end = utcMidnight(o.now);
  const start = new Date(end.getTime() - o.days * DAY_MS);
  const boundaries = anniversaries(start, end);
  const firstPeriodEnd = boundaries[1]!;
  const openPeriodStart = [...boundaries].reverse().find((b) => b.getTime() < end.getTime())!;
  const r = rng(mix(o.seed, 0));

  const customers: SimCustomer[] = Array.from({ length: o.customers }, (_, i) => ({
    ref: `sim-${o.seed}-${i + 1}`,
    name: `Simulated customer ${i + 1}`,
    plan: planFor(r),
  }));

  // 10% move between pro and basic inside the open period (both price api_calls, so nothing goes unbilled)
  const movable = customers.filter((c) => c.plan !== 'team');
  const changeWindow = end.getTime() - openPeriodStart.getTime() - 2 * 3_600_000;
  for (const c of pick(r, movable, Math.min(movable.length, Math.round(0.1 * o.customers)))) {
    const at = openPeriodStart.getTime() + 3_600_000 + Math.floor(r() * changeWindow);
    c.planChange = { to: c.plan === 'pro' ? 'basic' : 'pro', at: new Date(Math.floor(at / 1000) * 1000) };
  }

  const history: EventInput[] = [];
  customers.forEach((c, i) => {
    const burstDays = pick(r, Array.from({ length: o.days }, (_, d) => d), Math.min(2, o.days));
    const common = { customerRef: c.ref, from: start, to: end, burstDays };
    history.push(...generateEvents({ ...common, meter: 'api_calls', perDay: API_CALLS_PER_DAY, seed: mix(o.seed, i + 1, 1) }));
    if (c.plan === 'team') {
      const seats = intBetween(r, 5, 40);
      history.push(
        ...generateEvents({ ...common, meter: 'seats', perDay: SEAT_READINGS_PER_DAY, seed: mix(o.seed, i + 1, 2), maxQuantity: seats }),
      );
    }
  });
  history.sort((a, b) => a.occurredAt.localeCompare(b.occurredAt) || a.eventId.localeCompare(b.eventId));

  const batches: EventInput[][] = [];
  for (let i = 0; i < history.length; i += BATCH_SIZE) batches.push(history.slice(i, i + BATCH_SIZE));

  const resendCount = batches.length === 0 ? 0 : Math.max(1, Math.round(0.02 * batches.length));
  const resend = pick(r, batches, resendCount).map((b) => b.map((e) => ({ ...e })));

  // late events only when the first period can be invoiced before the run ends
  const lateEvents: EventInput[] = [];
  if (history.length > 0 && firstPeriodEnd.getTime() + GRACE_MS <= end.getTime()) {
    const count = Math.max(1, Math.round(0.01 * history.length));
    const span = firstPeriodEnd.getTime() - start.getTime();
    for (let k = 0; k < count; k++) {
      const c = customers[Math.floor(r() * customers.length)]!;
      lateEvents.push({
        eventId: `${c.ref}-api_calls-late-${k}`,
        customerRef: c.ref,
        meterCode: 'api_calls',
        quantity: intBetween(r, 1, 50),
        occurredAt: new Date(start.getTime() + Math.floor(r() * span)).toISOString(),
      });
    }
  }

  return {
    seed: o.seed,
    start,
    end,
    versionFrom: new Date(start.getTime() - DAY_MS),
    firstPeriodEnd,
    openPeriodStart,
    meters: METERS,
    plans: PLANS,
    customers,
    batches,
    resend,
    lateEvents,
  };
}
