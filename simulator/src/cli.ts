import { parseArgs } from 'node:util';
import { ApiError, BillingApi, type IngestResult, type IngestStatus } from './api.ts';
import { buildScenario, type Scenario } from './scenario.ts';
import type { EventInput } from './usage.ts';

const USAGE = `Usage: node src/cli.ts [options]

  --base-url URL          API base (default http://localhost:8080)
  --admin-user NAME       ADMIN user for HTTP Basic (default admin)
  --admin-password PASS   its password (default admin-dev-password)
  --api-key KEY           seller ingestion key (default dev-ingestion-key)
  --customers N           customers to simulate (default 50)
  --days N                days of history; subscriptions start N days ago (default 45)
  --seed N                same seed + same day = the same run (default 42)
  --settle                after the late events: re-rate due periods, run reconciliation, exit 1 on a MISMATCH
  --wait-seconds N        how long to wait for the first periods to be invoiced (default 180)
  --concurrency N         event batches in flight at once (default 4)
  --help`;

interface Options {
  baseUrl: string;
  adminUser: string;
  adminPassword: string;
  apiKey: string;
  customers: number;
  days: number;
  seed: number;
  settle: boolean;
  waitSeconds: number;
  concurrency: number;
}

function parse(argv: string[]): Options {
  const { values } = parseArgs({
    args: argv,
    options: {
      'base-url': { type: 'string', default: 'http://localhost:8080' },
      'admin-user': { type: 'string', default: 'admin' },
      'admin-password': { type: 'string', default: 'admin-dev-password' },
      'api-key': { type: 'string', default: 'dev-ingestion-key' },
      customers: { type: 'string', default: '50' },
      days: { type: 'string', default: '45' },
      seed: { type: 'string', default: '42' },
      settle: { type: 'boolean', default: false },
      'wait-seconds': { type: 'string', default: '180' },
      concurrency: { type: 'string', default: '4' },
      help: { type: 'boolean', default: false },
    },
  });
  if (values.help) {
    console.log(USAGE);
    process.exit(0);
  }
  const int = (name: string, value: string, min: number, max: number) => {
    const n = Number(value);
    if (!Number.isInteger(n) || n < min || n > max) throw new Error(`--${name} must be an integer in ${min}..${max}`);
    return n;
  };
  return {
    baseUrl: values['base-url'].replace(/\/$/, ''),
    adminUser: values['admin-user'],
    adminPassword: values['admin-password'],
    apiKey: values['api-key'],
    customers: int('customers', values.customers, 1, 10_000),
    days: int('days', values.days, 1, 365),
    seed: int('seed', values.seed, 0, 2 ** 31 - 1),
    settle: values.settle,
    waitSeconds: int('wait-seconds', values['wait-seconds'], 0, 3600),
    concurrency: int('concurrency', values.concurrency, 1, 32),
  };
}

const log = (message: string) => console.log(`[simulator] ${message}`);
const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

/** Runs `work` over `items` with at most `limit` in flight, keeping results in input order. */
async function pool<T, R>(items: T[], limit: number, work: (item: T) => Promise<R>): Promise<R[]> {
  const results = new Array<R>(items.length);
  let next = 0;
  const runners = Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (next < items.length) {
      const i = next++;
      results[i] = await work(items[i]!);
    }
  });
  await Promise.all(runners);
  return results;
}

type Tally = Record<IngestStatus, number>;

function tally(results: IngestResult[][], into: Tally = { ACCEPTED: 0, DUPLICATE: 0, CONFLICT: 0, REJECTED: 0 }): Tally {
  for (const batch of results) for (const r of batch) into[r.status]++;
  return into;
}

async function send(api: BillingApi, batches: EventInput[][], concurrency: number): Promise<IngestResult[][]> {
  return pool(batches, concurrency, (b) => api.sendEvents(b));
}

/** The order matters: usage is in before a subscription exists, so the scheduler never closes a period early. */
async function run(o: Options, s: Scenario): Promise<number> {
  const api = new BillingApi(o);
  const started = Date.now();
  log(`seed ${s.seed}: ${s.customers.length} customers, ${s.start.toISOString()} .. ${s.end.toISOString()}`);

  // 1. catalog
  for (const meter of s.meters) await api.createMeter(meter);
  for (const plan of s.plans) {
    if (await api.createPlan(plan.code, plan.name)) {
      await api.createVersion(plan.code, s.versionFrom.toISOString(), plan.prices);
      log(`plan ${plan.code} created, prices from ${s.versionFrom.toISOString()}`);
    } else {
      log(`plan ${plan.code} exists, reused as it is`);
    }
  }

  // 2. customers
  const known = new Map<string, number>();
  const ids = new Map<string, number>();
  let created = 0;
  for (const c of s.customers) {
    const r = await api.customer(c.ref, c.name, known);
    ids.set(c.ref, r.id);
    if (r.created) created++;
  }
  log(`customers: ${created} created, ${s.customers.length - created} reused`);

  // 3. all history usage
  const historyCount = s.batches.reduce((n, b) => n + b.length, 0);
  log(`sending ${historyCount} events in ${s.batches.length} batches...`);
  const history = tally(await send(api, s.batches, o.concurrency));

  // 4. subscriptions from the start, 5. plan changes inside the open period
  const subscriptions = new Map<string, { id: number; created: boolean }>();
  for (const c of s.customers) subscriptions.set(c.ref, await api.subscribe(ids.get(c.ref)!, c.plan, s.start.toISOString()));
  const newSubscriptions = [...subscriptions.values()].filter((x) => x.created).length;
  log(`subscriptions: ${newSubscriptions} created, ${subscriptions.size - newSubscriptions} reused`);
  let changes = 0;
  for (const c of s.customers) {
    const sub = subscriptions.get(c.ref)!;
    if (c.planChange && sub.created) {
      await api.changePlan(sub.id, c.planChange.to, c.planChange.at.toISOString());
      changes++;
    }
  }
  log(`plan changes: ${changes}`);

  // 6. retries: some batches again, every event in them must be a DUPLICATE
  const resendCount = s.resend.reduce((n, b) => n + b.length, 0);
  log(`resending ${s.resend.length} batches (${resendCount} events) as duplicates...`);
  const resent = tally(await send(api, s.resend, o.concurrency));

  // 7. wait for the scheduler to invoice the first periods, 8. then the late events
  let late: Tally = { ACCEPTED: 0, DUPLICATE: 0, CONFLICT: 0, REJECTED: 0 };
  if (s.lateEvents.length > 0) {
    log(`waiting up to ${o.waitSeconds} s for the first periods to be invoiced...`);
    await waitForFirstInvoices(api, s, [...ids.values()], o.waitSeconds);
    const lateBatches: EventInput[][] = [];
    for (let i = 0; i < s.lateEvents.length; i += 1000) lateBatches.push(s.lateEvents.slice(i, i + 1000));
    log(`sending ${s.lateEvents.length} late events dated in the first period...`);
    late = tally(await send(api, lateBatches, o.concurrency));
  } else {
    log('no late events: the first period cannot be invoiced yet (use --days 33 or more)');
  }

  // 9. settle: re-rate, reconcile
  let rerated: number | null = null;
  let recon: { ok: number; mismatch: number; unbilled: number } | null = null;
  if (o.settle) {
    rerated = (await api.rerateDue()).count;
    const ours = new Set(ids.values());
    const rows = (await api.reconcile()).filter((r) => ours.has(r.customerId));
    recon = {
      ok: rows.filter((r) => r.status === 'OK').length,
      mismatch: rows.filter((r) => r.status === 'MISMATCH').length,
      unbilled: rows.filter((r) => r.status === 'UNBILLED').length,
    };
  }

  // 10. summary
  const docs = (await pool([...ids.values()], o.concurrency, (id) => api.documents(id))).flat();
  const all = tally([], { ...history });
  for (const t of [resent, late]) for (const k of Object.keys(t) as IngestStatus[]) all[k] += t[k];
  const sent = historyCount + resendCount + s.lateEvents.length;
  const line = (t: Tally) => `${t.ACCEPTED} accepted, ${t.DUPLICATE} duplicate, ${t.CONFLICT} conflict, ${t.REJECTED} rejected`;
  console.log(`
Summary (seed ${s.seed}, ${o.days} days, ${((Date.now() - started) / 1000).toFixed(1)} s)
  customers      ${s.customers.length} (${created} new), subscriptions ${newSubscriptions} new, plan changes ${changes}
  events sent    ${sent}
    history      ${historyCount}: ${line(history)}
    resent       ${resendCount}: ${line(resent)}
    late         ${s.lateEvents.length}: ${line(late)}
  all events     ${line(all)}
  documents      ${docs.filter((d) => d.type === 'INVOICE').length} invoices, ${docs.filter((d) => d.type === 'ADJUSTMENT').length} adjustments${
    rerated === null ? '' : ` (${rerated} issued by this re-rate)`
  }${recon === null ? '' : `\n  reconciliation ${recon.ok} ok, ${recon.mismatch} mismatches, ${recon.unbilled} unbilled`}`);

  if (all.CONFLICT > 0 || all.REJECTED > 0) {
    log('some events were not stored: see the counts above');
  }
  return recon !== null && recon.mismatch > 0 ? 1 : 0;
}

/** Polls each customer's periods until the one that starts at the scenario start is INVOICED. */
async function waitForFirstInvoices(api: BillingApi, s: Scenario, customerIds: number[], waitSeconds: number) {
  const deadline = Date.now() + waitSeconds * 1000;
  const startIso = s.start.toISOString().replace('.000Z', 'Z');
  for (;;) {
    const periods = await pool(customerIds, 8, (id) => api.periods(id));
    const pending = periods.filter((ps) => !ps.some((p) => p.from === startIso && p.state === 'INVOICED')).length;
    if (pending === 0) {
      log('first periods invoiced');
      return;
    }
    if (Date.now() >= deadline) {
      throw new Error(`${pending} first periods still not invoiced after ${waitSeconds} s: is the close scheduler running?`);
    }
    await sleep(5000);
  }
}

try {
  const options = parse(process.argv.slice(2));
  const scenario = buildScenario({ customers: options.customers, days: options.days, seed: options.seed, now: new Date() });
  process.exitCode = await run(options, scenario);
} catch (e) {
  console.error(`[simulator] ${e instanceof ApiError ? `${e.code}: ${e.message}` : (e as Error).message}`);
  process.exitCode = 2;
}
