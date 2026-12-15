/**
 * Seeds the period-close benchmark through the REST API: plan `bench`, N customers `close-<run>-<n>`, each
 * subscribed 40 days ago, so its first period ended about 10 days ago and is due. The events themselves are
 * inserted by seed-close.sql (a million REST calls would measure ingestion, not the close).
 * Prints one JSON line for run.sh: {run, customers, periodFrom, periodTo}.
 *
 *   node bench/seed-close.ts [--base-url URL] [--customers 1000]
 */
import { parseArgs } from 'node:util';
import { BillingApi } from '../simulator/src/api.ts';

const { values } = parseArgs({
  options: {
    'base-url': { type: 'string', default: 'http://localhost:8080' },
    'admin-user': { type: 'string', default: 'admin' },
    'admin-password': { type: 'string', default: 'admin-dev-password' },
    customers: { type: 'string', default: '1000' },
    concurrency: { type: 'string', default: '8' },
  },
});

const DAY = 86_400_000;
const customers = Number(values.customers);
const api = new BillingApi({
  baseUrl: values['base-url'].replace(/\/$/, ''),
  adminUser: values['admin-user'],
  adminPassword: values['admin-password'],
  apiKey: 'unused',
});

const today = new Date(new Date().toISOString().slice(0, 10) + 'T00:00:00Z');
const start = new Date(today.getTime() - 40 * DAY);
// the first anniversary period: one month on, the anchor day clamped like the server's billing calendar
const lastDay = new Date(Date.UTC(start.getUTCFullYear(), start.getUTCMonth() + 2, 0)).getUTCDate();
const end = new Date(Date.UTC(start.getUTCFullYear(), start.getUTCMonth() + 1, Math.min(start.getUTCDate(), lastDay)));

await api.createMeter({ code: 'api_calls', unit: 'call', aggregation: 'SUM' });
if (await api.createPlan('bench', 'Benchmark')) {
  await api.createVersion('bench', '2020-01-01T00:00:00Z', [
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
  ]);
}

const run = Date.now().toString(36);
const known = new Map<string, number>();
let next = 0;
const workers = Array.from({ length: Number(values.concurrency) }, async () => {
  while (next < customers) {
    const n = ++next;
    const { id } = await api.customer(`close-${run}-${n}`, `Close benchmark ${n}`, known);
    await api.subscribe(id, 'bench', start.toISOString());
  }
});
await Promise.all(workers);

console.log(JSON.stringify({ run, customers, periodFrom: start.toISOString(), periodTo: end.toISOString() }));
