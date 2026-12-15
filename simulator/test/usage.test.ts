import { describe, expect, it } from 'vitest';
import { rng } from '../src/random.ts';
import { generateEvents, hourlyWeight } from '../src/usage.ts';

const base = {
  customerRef: 'sim-42-1',
  meter: 'api_calls',
  from: new Date('2027-01-01T00:00:00Z'),
  to: new Date('2027-01-15T00:00:00Z'),
  perDay: 60,
  seed: 42,
};

function perDayCounts(events: { occurredAt: string }[], from: Date, days: number): number[] {
  const counts = new Array<number>(days).fill(0);
  for (const e of events) {
    const day = Math.floor((Date.parse(e.occurredAt) - from.getTime()) / 86_400_000);
    counts[day] = (counts[day] ?? 0) + 1;
  }
  return counts;
}

describe('rng', () => {
  it('is deterministic per seed and stays in [0, 1)', () => {
    const a = rng(7);
    const b = rng(7);
    const xs = Array.from({ length: 1000 }, () => a());
    expect(Array.from({ length: 1000 }, () => b())).toEqual(xs);
    expect(xs.every((x) => x >= 0 && x < 1)).toBe(true);
    expect(rng(8)()).not.toBe(rng(7)());
  });
});

describe('hourlyWeight', () => {
  it('busiest hour is at least three times the quietest', () => {
    const weights = Array.from({ length: 24 }, (_, h) => hourlyWeight(h));
    expect(weights.every((w) => w > 0)).toBe(true);
    expect(Math.max(...weights)).toBeGreaterThanOrEqual(3 * Math.min(...weights));
  });

  it('peaks in the UTC afternoon and is quiet at night', () => {
    expect(hourlyWeight(15)).toBeGreaterThan(hourlyWeight(9));
    expect(hourlyWeight(3)).toBeLessThan(hourlyWeight(9));
  });
});

describe('generateEvents', () => {
  it('same seed gives the same events', () => {
    expect(generateEvents(base)).toEqual(generateEvents(base));
    expect(generateEvents({ ...base, seed: 43 })).not.toEqual(generateEvents(base));
  });

  it('keeps every event inside [from, to), in time order', () => {
    const events = generateEvents(base);
    const times = events.map((e) => Date.parse(e.occurredAt));
    expect(times.every((t) => t >= base.from.getTime() && t < base.to.getTime())).toBe(true);
    expect([...times].sort((x, y) => x - y)).toEqual(times);
  });

  it('busy hours get more events than quiet ones', () => {
    const events = generateEvents({ ...base, perDay: 400 });
    const byHour = new Array<number>(24).fill(0);
    for (const e of events) byHour[new Date(e.occurredAt).getUTCHours()]! += 1;
    expect(byHour[15]!).toBeGreaterThan(3 * byHour[3]!);
  });

  it('burst days have at least three times the events of an average day', () => {
    const counts = perDayCounts(generateEvents({ ...base, burstDays: [3, 9] }), base.from, 14);
    const normal = counts.filter((_, d) => d !== 3 && d !== 9);
    const average = normal.reduce((a, b) => a + b, 0) / normal.length;
    expect(counts[3]!).toBeGreaterThanOrEqual(3 * average);
    expect(counts[9]!).toBeGreaterThanOrEqual(3 * average);
  });

  it('averages about perDay events a day', () => {
    const counts = perDayCounts(generateEvents(base), base.from, 14);
    const average = counts.reduce((a, b) => a + b, 0) / counts.length;
    expect(average).toBeGreaterThan(0.8 * base.perDay);
    expect(average).toBeLessThan(1.2 * base.perDay);
  });

  it('ids are unique per customer and meter, as <ref>-<meter>-<n>', () => {
    const events = generateEvents(base);
    const ids = events.map((e) => e.eventId);
    expect(new Set(ids).size).toBe(ids.length);
    expect(ids[0]).toBe('sim-42-1-api_calls-0');
    expect(ids.at(-1)).toBe(`sim-42-1-api_calls-${ids.length - 1}`);
    expect(events.every((e) => e.customerRef === 'sim-42-1' && e.meterCode === 'api_calls')).toBe(true);
  });

  it('quantities are positive integers up to maxQuantity', () => {
    const events = generateEvents({ ...base, maxQuantity: 12 });
    expect(events.every((e) => Number.isInteger(e.quantity) && e.quantity >= 1 && e.quantity <= 12)).toBe(true);
    expect(new Set(events.map((e) => e.quantity)).size).toBeGreaterThan(5);
  });
});
