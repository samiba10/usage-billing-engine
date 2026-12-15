# Simulator

A command-line tool that fills a running billing engine with believable customers and usage, then checks
that billing still adds up. It only uses the public REST API, as a seller's systems would. It lives in
`simulator/`: TypeScript run directly by Node 22.18+ (type stripping, no build step), tested with Vitest.

```bash
make up                                                   # the app on :8080
make simulate ARGS="--customers 50 --days 45 --seed 42 --settle"
# or: cd simulator && npm ci && node src/cli.ts --customers 50 --days 45 --seed 42 --settle
```

| Option | Default | Meaning |
|---|---|---|
| `--base-url` | `http://localhost:8080` | the API |
| `--admin-user`, `--admin-password` | `admin`, `admin-dev-password` | an ADMIN user (HTTP Basic) |
| `--api-key` | `dev-ingestion-key` | the seller key for `POST /v1/events` |
| `--customers` | 50 | customers to simulate (1..10,000) |
| `--days` | 45 | days of history; subscriptions start this many days ago |
| `--seed` | 42 | the same seed on the same day gives exactly the same run |
| `--settle` | off | after the late events: re-rate due periods, run reconciliation, exit 1 on a `MISMATCH` |
| `--wait-seconds` | 180 | how long to wait for the first periods to be invoiced |
| `--concurrency` | 4 | event batches in flight at once |

Exit codes: 0 done, 1 `--settle` found a mismatch, 2 an error (bad option, API error, the wait timed out).

## What it builds

Everything is decided up front from the seed and today's date (`buildScenario`), so a run can be
repeated exactly. Times are whole UTC days: history runs from `days` before today's 00:00 UTC to it.

- **Meters**: `api_calls` (SUM, call) and `seats` (MAX, seat).
- **Plans**: `pro` ($49 flat + tiered api calls) and `basic` ($19 flat + tiered api calls), as in the
  billing-core test fixtures, and `team` ($10 per seat at the peak + $0.0008 per call). Prices start one day
  before the subscriptions. A plan that already exists is reused as it is.
- **Customers** `sim-<seed>-<n>`: each draws its plan with odds of 50% `pro`, 30% `basic`, 20% `team`
  (seed 42 with 50 customers gives 20, 21 and 9). Each sends only the meters its plan prices.
- **Usage** (`generateEvents`): about 60 `api_calls` events a day per customer (quantity 1..50) and 2 seat
  readings a day for `team` customers. The day's count varies by +/-20%. Hours follow a working-day curve
  that peaks at 15:00 UTC (`hourlyWeight`; the busiest hour is about 6 x the quietest). Each customer has 2
  burst days with 5 x the traffic. Ids are `<customerRef>-<meter>-<n>`, so a rerun sends the same ids.
- **Plan changes**: 10% of customers move between `pro` and `basic` at a random time inside the open
  period (both price api calls, so nothing becomes unbilled).
- **Retries**: 2% of the batches (at least 1) are sent again. Every event in them must come back
  `DUPLICATE`.
- **Late events**: 1% more `api_calls` events (ids `...-late-<n>`), dated inside each subscription's first
  period and sent only after that period is invoiced. A re-rate must bill them as adjustments. They are
  skipped when the first period cannot be invoiced yet (fewer than about 33 days of history).

## The order of a run

The order keeps the close scheduler from invoicing a period before its usage is in:

1. Create the meters and plans (409 = exists, reuse).
2. Create the customers (409 = reuse by external ref).
3. Send all history events, oldest first, in batches of up to 1,000.
4. Create the subscriptions, starting `days` ago (409 = reuse the active one).
5. Apply the plan changes (new subscriptions only).
6. Resend the duplicate batches.
7. Poll each customer's periods until the first one is `INVOICED` (the app's close job runs every
   minute; max `--wait-seconds`).
8. Send the late events.
9. With `--settle`: `POST /v1/periods/rerate-due`, then `POST /v1/reconciliation/run`, counting only this
   run's customers.
10. Print a summary.

## A real run

Run on 2026-12-15 against an empty database: the app jar plus PostgreSQL 16 in Docker, on the cloud
build machine. Times depend on the machine. These are the outputs as printed.

```text
$ node src/cli.ts --customers 50 --days 45 --seed 42 --settle
[simulator] seed 42: 50 customers, 2026-10-31T00:00:00.000Z .. 2026-12-15T00:00:00.000Z
[simulator] plan pro created, prices from 2026-10-30T00:00:00.000Z
[simulator] plan basic created, prices from 2026-10-30T00:00:00.000Z
[simulator] plan team created, prices from 2026-10-30T00:00:00.000Z
[simulator] customers: 50 created, 0 reused
[simulator] sending 159931 events in 160 batches...
[simulator] subscriptions: 50 created, 0 reused
[simulator] plan changes: 5
[simulator] resending 3 batches (3000 events) as duplicates...
[simulator] waiting up to 180 s for the first periods to be invoiced...
[simulator] first periods invoiced
[simulator] sending 1599 late events dated in the first period...

Summary (seed 42, 45 days, 67.2 s)
  customers      50 (50 new), subscriptions 50 new, plan changes 5
  events sent    164530
    history      159931: 159931 accepted, 0 duplicate, 0 conflict, 0 rejected
    resent       3000: 0 accepted, 3000 duplicate, 0 conflict, 0 rejected
    late         1599: 1599 accepted, 0 duplicate, 0 conflict, 0 rejected
  all events     161530 accepted, 3000 duplicate, 0 conflict, 0 rejected
  documents      50 invoices, 50 adjustments (50 issued by this re-rate)
  reconciliation 59 ok, 0 mismatches, 0 unbilled
```

- 159,931 history events went in once each. The 3 resent batches (3,000 events) all came back `DUPLICATE`.
- The close job invoiced each customer's first period, 31 Oct to 30 Nov (the anchor day 31 clamps to 30
  November). That gave 50 invoices.
- The 1,599 late events then arrived after those invoices. The re-rate billed them as 50 adjustment
  documents, one per customer.
- Reconciliation then found every invoiced period and meter `OK`: 50 `api_calls` rows and 9 `seats` rows,
  0 mismatches, 0 unbilled. This is the spec's end-to-end check: simulator, close, late events, re-rate,
  reconciliation.

The same command again, a few minutes later:

```text
Summary (seed 42, 45 days, 42.9 s)
  customers      50 (0 new), subscriptions 0 new, plan changes 0
  events sent    164530
    history      159931: 0 accepted, 159931 duplicate, 0 conflict, 0 rejected
    resent       3000: 0 accepted, 3000 duplicate, 0 conflict, 0 rejected
    late         1599: 0 accepted, 1599 duplicate, 0 conflict, 0 rejected
  all events     0 accepted, 164530 duplicate, 0 conflict, 0 rejected
  documents      50 invoices, 50 adjustments (0 issued by this re-rate)
  reconciliation 59 ok, 0 mismatches, 0 unbilled
```

Nothing new was created and every event was a `DUPLICATE`. In the database, the 161,530 stored events of
`sim-42-*` hold `sum(duplicate_count)` = 167,530: 3,000 from the first run's retries plus all 164,530
events of the second run.

## Tests

`cd simulator && npm test` runs 20 Vitest tests on the pure parts, with no server:

- `usage.test.ts`: same seed, same events; events inside `[from, to)` and in time order; the busiest hour
  at least 3 x the quietest; burst days at least 3 x an average day; about `perDay` a day; unique ids;
  quantities are positive integers.
- `scenario.test.ts`: the same run for the same seed and day; the range; customer refs and plans; meters
  per plan; batches of at most 1,000; resent events are exact copies of earlier ones; late events inside the
  first period; plan changes inside the open period; no late events when the first period cannot be
  invoiced; anniversary dates clamp like the server's billing calendar.

The CI job `simulator` runs `npm ci`, `npm run typecheck` and `npm test`. The live run above is not
in CI: it needs a running app and takes about a minute.
