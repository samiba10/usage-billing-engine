/**
 * Folds one bench run (k6 summary exports, seed timing, EXPLAIN, PostgreSQL settings) into the JSON that
 * bench/run.sh writes to bench/results/. Usage: node bench/summarize.ts <workdir> <host> <k6 version> <docker>
 */
import { readFileSync } from 'node:fs';
import { cpus, totalmem, type as osType, release } from 'node:os';
import { join } from 'node:path';

const [dir, host, k6Version, docker] = process.argv.slice(2) as [string, string, string, string];
const read = (name: string) => readFileSync(join(dir, name), 'utf8');

interface Metric {
  count?: number;
  rate?: number;
  value?: number;
  avg?: number;
  med?: number;
  max?: number;
  'p(95)'?: number;
  'p(99)'?: number;
}
const metrics = (name: string): Record<string, Metric> => (JSON.parse(read(`${name}.json`)) as { metrics: Record<string, Metric> }).metrics;
const measured = (all: Record<string, Metric>, base: string) => all[`${base}{kind:measured}`];
const ms = (m: Metric | undefined) => ({ avg: m?.avg, med: m?.med, p95: m?.['p(95)'], p99: m?.['p(99)'], max: m?.max });
const round = (n: number | undefined) => (n === undefined ? undefined : Math.round(n));

const batch = metrics('ingest-batch');
const single = metrics('ingest-single');
const close = metrics('close');
const seed = JSON.parse(read('seed.json')) as { customers: number; periodFrom: string; periodTo: string };

const result = {
  date: new Date().toISOString(),
  host,
  machine: { os: `${osType()} ${release()}`, cpu: cpus()[0]?.model, cpus: cpus().length, memoryBytes: totalmem(), docker },
  k6: k6Version,
  postgres: JSON.parse(read('postgres.json')) as unknown,
  ingestBatch: {
    vus: 8,
    requests: measured(batch, 'http_reqs')?.count,
    requestsPerSecond: measured(batch, 'http_reqs')?.rate,
    eventsAccepted: batch.events_accepted?.count,
    eventsPerSecond: round(batch.events_accepted?.rate),
    failedRate: measured(batch, 'http_req_failed')?.value,
    durationMs: ms(measured(batch, 'http_req_duration')),
  },
  ingestSingle: {
    vus: 32,
    requests: measured(single, 'http_reqs')?.count,
    eventsAccepted: single.events_accepted?.count,
    eventsPerSecond: round(single.events_accepted?.rate),
    failedRate: measured(single, 'http_req_failed')?.value,
    durationMs: ms(measured(single, 'http_req_duration')),
  },
  close: {
    customers: seed.customers,
    period: [seed.periodFrom, seed.periodTo],
    seedSqlSeconds: Number(read('seed-seconds')),
    periodsClosed: close.periods_closed?.max,
    serverMillis: close.close_millis?.max,
    requestMs: measured(close, 'http_req_duration')?.max,
  },
  explainTotalsQuery: read('explain.txt').trim().split('\n'),
};
console.log(JSON.stringify(result, null, 2));
