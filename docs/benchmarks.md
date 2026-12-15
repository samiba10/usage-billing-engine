# Benchmarks

Two questions, measured with [k6](https://k6.io) against the real app and PostgreSQL:

1. **Ingestion**: how many usage events per second can the API take?
   Target: 5,000 events/s with batches of 1,000.
2. **Period close**: how long does it take to close 1,000 customers' periods when they hold 1,000,000
   events? Target: under 60 s.

Every number on this page comes from one run, written to `bench/results/<date>-<host>.json`. The machine
is named next to it. These are targets, not promises: a miss would be published here with its bottleneck.

## How to run

```bash
make bench
```

`bench/run.sh` then does five things:

1. Starts PostgreSQL and the app (`docker compose`) with `bench/compose.bench.yml`. This override turns
   the close scheduler off, so the seeded periods wait for the measured call.
2. Runs two ingestion scenarios, `DURATION` each (60 s by default).
3. Seeds the close:
   - `CUSTOMERS` (1,000) customers and their `bench` subscriptions are created through the REST API
     (`bench/seed-close.ts`, reusing the simulator's client).
   - `EVENTS_PER_CUSTOMER` (1,000) events each go in through SQL (`bench/seed-close.sql`, `generate_series`).
     Sending 1M events through the API would only measure ingestion again. The rows carry the same payload
     hash the API would store.
4. Makes one `POST /v1/periods/close-due` call (`bench/k6/close.js`).
5. Records:
   - the hardware;
   - the PostgreSQL settings;
   - an `EXPLAIN ANALYZE` of the usage totals query the close runs for every period.

k6 is taken from `PATH`, or else downloaded from its GitHub release into `bench/.k6/` (`K6_VERSION`,
default `v2.4.0`). Other knobs:

- `BASE_URL`;
- `HOST_LABEL` (the result file name);
- `SKIP_UP=1` (use a stack that is already running);
- `PSQL` (how to reach the database).

| Scenario | Script | Load | Counts as success |
|---|---|---|---|
| Batched ingestion | `bench/k6/ingest-batch.js` | 8 VUs, 1,000 unique events per `POST /v1/events` | every event `ACCEPTED`, < 1% failed requests |
| Single events | `bench/k6/ingest-single.js` | 32 VUs, one event per `POST /v1/events/one` | `202` + `ACCEPTED` |
| Period close | `bench/k6/close.js` | one request | closes exactly `CUSTOMERS` periods |

Only the measured requests are tagged (`kind:measured`), so the one-off setup calls in each script are
left out of the numbers. Those calls create the meter (`409` when it exists) and a fresh customer.

## Results

### Cloud dev container, 2026-12-15

File: `bench/results/2026-12-15-cloud-container.json`.

**Machine**

| | |
|---|---|
| Hardware | 4 vCPUs (Intel Xeon @ 2.30GHz), 15.7 GiB RAM |
| OS | Linux 6.18, Ubuntu 24.04.5 |
| Docker | 29.9.3 |
| PostgreSQL | 16.16 (`postgres:16-alpine`), default settings: `shared_buffers` 128MB, `work_mem` 4MB |
| App | the same jar the image runs, started with `java -jar`, scheduler off, `SKIP_UP=1` |
| Load generator | k6 v2.4.0, same machine |

The app ran outside Docker because this sandbox cannot build the image (CI builds it). k6, the app and
PostgreSQL shared the same 4 vCPUs.

| Scenario | Result | p95 | p99 | Target | Verdict |
|---|---|---|---|---|---|
| Batched ingestion, 8 VUs, 60 s | **11,376 events/s** (687 requests x 1,000, all `ACCEPTED`, 0 failed) | 980 ms per batch | 1,246 ms | 5,000 events/s | met, 2.3x |
| Single events, 32 VUs, 60 s | **1,797 events/s** (108,166 requests, 0 failed) | 35.7 ms | 47.0 ms | - | - |
| Close 1,000 periods, 1,000,000 events | **7.2 s** (server 7,164 ms, request 7,229 ms) | - | - | < 60 s | met, 8x |

**Close in detail**

- The seeded periods ran from 2026-11-05 to 2026-12-05, 1,000 events per customer.
- The SQL seed took 43 s. Seeding is not measured.
- At close time the table held 1,895,582 events. The extra 0.9M came from the ingestion runs and earlier
  dry runs on the same database.
- The close works through the periods one by one: about **7.2 ms per period**.
- For one of those periods, the usage totals query took **3.0 ms**. It is an index scan on
  `usage_events_customer_occurred (customer_id, occurred_at desc, id desc)`: 1,000 rows, 1,014 buffers, no
  sort.
- The rest of the 7.2 ms goes to:
  - rating;
  - the invoice and its lines;
  - the gapless number;
  - the period update.
- Each period commits in its own transaction.

### Sami's Mac

Pending: `make bench` on the Mac, with the model, CPU and RAM next to the numbers.

## What would move the numbers

Both targets were met, so nothing here is planned work. If the event volume per period grew, these are the
known next steps:

- **Batched ingestion** runs one transaction per batch, but inside it one
  `INSERT ... ON CONFLICT DO NOTHING RETURNING id` per event: about 1,000 round trips per batch.
  - A multi-row insert per batch (one statement, `unnest` arrays) would cut most of those round trips.
  - More VUs or a larger connection pool would show where PostgreSQL's write path saturates.
- **Close** grows with the events per period, because the totals query reads every event row:
  - 1,000 rows take 3 ms.
  - At 100,000 events per customer the query would dominate the close.
  - The fix would be an hourly rollup table, `(customer_id, meter_code, hour) -> sum, max, count`, kept in
    step at ingestion. The close would then read about 720 rows per month instead of every event.
- **Close** is also serial. Closing periods in parallel would be safe, because the document number
  sequence is already proven gapless under concurrency. That gives a near-linear speed-up up to the
  connection pool size.
