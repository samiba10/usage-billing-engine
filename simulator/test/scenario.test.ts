import { describe, expect, it } from 'vitest';
import { anniversaries, buildScenario } from '../src/scenario.ts';

const now = new Date('2026-12-15T10:37:00Z');
const options = { customers: 50, days: 45, seed: 42, now };

describe('anniversaries', () => {
  it('steps one month at a time, clamping the anchor day to short months', () => {
    expect(anniversaries(new Date('2026-10-31T00:00:00Z'), new Date('2027-03-01T00:00:00Z')).map((d) => d.toISOString())).toEqual([
      '2026-10-31T00:00:00.000Z',
      '2026-11-30T00:00:00.000Z',
      '2026-12-31T00:00:00.000Z',
      '2027-01-31T00:00:00.000Z',
      '2027-02-28T00:00:00.000Z',
      '2027-03-31T00:00:00.000Z',
    ]);
  });
});

describe('buildScenario', () => {
  const s = buildScenario(options);
  const history = s.batches.flat();

  it('is the same for the same seed and day', () => {
    expect(buildScenario({ ...options, now: new Date('2026-12-15T23:59:00Z') })).toEqual(s);
    expect(buildScenario({ ...options, seed: 43 })).not.toEqual(s);
  });

  it('runs from `days` before today (UTC midnight) to today', () => {
    expect(s.end.toISOString()).toBe('2026-12-15T00:00:00.000Z');
    expect(s.start.toISOString()).toBe('2026-10-31T00:00:00.000Z');
    const times = history.map((e) => Date.parse(e.occurredAt));
    expect(times.reduce((a, b) => Math.min(a, b))).toBeGreaterThanOrEqual(s.start.getTime());
    expect(times.reduce((a, b) => Math.max(a, b))).toBeLessThan(s.end.getTime());
  });

  it('names customers sim-<seed>-<n> on pro, basic and team', () => {
    expect(s.customers).toHaveLength(50);
    expect(s.customers[0]!.ref).toBe('sim-42-1');
    expect(s.customers[49]!.ref).toBe('sim-42-50');
    expect(new Set(s.customers.map((c) => c.plan))).toEqual(new Set(['pro', 'basic', 'team']));
    expect(s.plans.map((p) => p.code)).toEqual(['pro', 'basic', 'team']);
  });

  it('sends each customer only the meters its plan prices', () => {
    const plan = new Map(s.customers.map((c) => [c.ref, c.plan]));
    for (const e of history) {
      const p = plan.get(e.customerRef);
      expect(p === 'team' || e.meterCode === 'api_calls').toBe(true);
    }
    expect(history.some((e) => e.meterCode === 'seats')).toBe(true);
  });

  it('batches hold at most 1,000 events, ids unique across the run', () => {
    expect(s.batches.every((b) => b.length >= 1 && b.length <= 1000)).toBe(true);
    const ids = [...history, ...s.lateEvents].map((e) => `${e.customerRef}/${e.eventId}`);
    expect(new Set(ids).size).toBe(ids.length);
  });

  it('resends about 2% of batches as exact copies of earlier events', () => {
    expect(s.resend.length).toBe(Math.max(1, Math.round(0.02 * s.batches.length)));
    const sent = new Map(history.map((e) => [`${e.customerRef}/${e.eventId}`, e]));
    for (const e of s.resend.flat()) {
      expect(sent.get(`${e.customerRef}/${e.eventId}`)).toEqual(e);
    }
    expect(s.resend.flat().length).toBeGreaterThan(0);
  });

  it('dates about 1% late events inside the first period', () => {
    expect(s.lateEvents.length).toBe(Math.max(1, Math.round(0.01 * history.length)));
    expect(s.firstPeriodEnd.toISOString()).toBe('2026-11-30T00:00:00.000Z');
    for (const e of s.lateEvents) {
      const t = Date.parse(e.occurredAt);
      expect(t).toBeGreaterThanOrEqual(s.start.getTime());
      expect(t).toBeLessThan(s.firstPeriodEnd.getTime());
      expect(e.meterCode).toBe('api_calls');
      expect(e.eventId).toMatch(/-api_calls-late-\d+$/);
    }
  });

  it('changes the plan of 10% of customers inside the open period, between pro and basic', () => {
    const changes = s.customers.filter((c) => c.planChange);
    expect(changes).toHaveLength(5);
    expect(s.openPeriodStart.toISOString()).toBe('2026-11-30T00:00:00.000Z');
    for (const c of changes) {
      const at = c.planChange!.at.getTime();
      expect(at).toBeGreaterThan(s.openPeriodStart.getTime());
      expect(at).toBeLessThan(s.end.getTime());
      expect(['pro', 'basic']).toContain(c.plan);
      expect(c.planChange!.to).toBe(c.plan === 'pro' ? 'basic' : 'pro');
    }
  });

  it('has no late events when the first period cannot be invoiced yet', () => {
    const short = buildScenario({ ...options, days: 20 });
    expect(short.lateEvents).toEqual([]);
    expect(short.openPeriodStart.getTime()).toBe(short.start.getTime());
  });
});
