# Usage-based billing engine - design

Date: 9 Dec 2026 - Owner: Sami Banat (`samiba10/usage-billing-engine`) - Status: approved by Sami, 9 Dec 2026

## 1. Intent

A portfolio project that proves two things to a hiring manager: senior backend depth, and real
billing-domain knowledge (11 years of telecom billing at Amdocs). It models **SaaS usage-based billing**
(API calls, storage, seats - the problem Stripe Billing / Orb / Metronome solve) and applies
**telecom-grade rigor** to it: no event counted twice, prices can be corrected and re-applied
(re-rating), mid-cycle plan changes are prorated, and a reconciliation job proves usage = invoiced.

Interview line: "I brought carrier-grade billing discipline to SaaS metering."

It is the second of three portfolio projects (after polishing Grand Hotel). It is built in the open
from Dec 2026; dates in git and on the CV stay truthful.

## 2. Goals, non-goals, anti-goals

**Goals**
- Correct money: every invoice is reproducible from raw events + plan version, to the cent.
- Idempotent ingestion at a real throughput, measured with k6.
- Tiered (graduated), volume, per-unit, package and flat recurring prices.
- Mid-cycle plan change with proration.
- Late events and price corrections handled by adjustment documents, never by editing a final invoice.
- Reconciliation report: raw usage vs invoiced quantity, per customer / meter / period.
- A React dashboard a billing-ops person could use, and docs a reviewer can read in 10 minutes.
- Tests that prove the hard parts (property-based tests for pricing, concurrency tests for ingestion and finalization).

**Non-goals** (stated in the README as "out of scope")
- Payments, collections, dunning, payment-provider integration.
- Tax calculation.
- Multi-currency and FX (Grand Hotel already shows this). One currency per deployment, USD by default.
- Multi-tenant (several sellers). One seller, many customers.
- Distinct-count meters (unique users), PDF invoices, emails. Possible later bonus steps.
- Microservices / Kafka now (see Approaches). Kafka ingestion is a possible later bonus behind the ingestion port.

**Anti-goals** (a failure even if it "works")
- Floating point anywhere near money or quantities.
- An event counted twice, or silently dropped.
- A finalized invoice that changes.
- Looking like a CRUD tutorial: effort must go to billing correctness, not plumbing.
- Numbers in the README that were not measured.

## 3. Approaches considered

| | Approach | Trade-off |
|---|---|---|
| **A (chosen)** | One Spring Boot app, strict internal modules (Spring Modulith), PostgreSQL. Rate from usage totals at period close; re-rating = recompute from raw events. | Effort goes into billing correctness; one DB transaction makes consistency simple; ~2 weeks. Not microservices - deliberate, Grand Hotel already shows microservices. |
| B | Microservices (ingest / rating / invoicing) over Kafka with outbox and idempotent consumers. | Kafka keyword and scale story, but 2-3x build time spent on plumbing; repeats Grand Hotel; Kafka costs money to host. |
| C | A + Kafka (Redpanda) for ingestion only. | Throughput story, more moving parts for no benefit at demo scale. Kept open: ingestion sits behind a port, so C can be a later step with a before/after benchmark. |

Sami picked **A**.

## 4. Domain model

All money is `BIGINT` minor units (cents). Unit prices can be below a cent ($0.0004 per API call), so
**unit prices are stored in micro-dollars** (`BIGINT`, 1 USD = 1,000,000). Quantities are `BIGINT` in the
meter's base unit (calls, MB-hours, seats). Line totals are computed exactly in micros and rounded **once
per line** to cents, half away from zero. `Math.multiplyExact` everywhere; overflow is an error, not a wrap.

| Entity | Key fields / rules |
|---|---|
| Customer | id, external_ref (seller's id), name, created_at |
| Meter | code (`api_calls`, `storage_mb_hours`, `seats`), unit, aggregation `SUM` or `MAX` |
| Plan | code, name |
| PlanVersion | plan, version n, effective_from, **immutable once any subscription uses it**; a price change = new version |
| Price (per plan version) | type `FLAT` (recurring fee), `PER_UNIT`, `TIERED` (graduated), `VOLUME`, `PACKAGE` (per block of N units); meter (for usage prices); tiers `[from, to) -> unit price micros (+ optional flat fee per tier)` |
| Subscription | customer, billing anchor (day of month), status; has **subscription segments**: (plan version, from, to) - a plan change closes one segment and opens the next |
| UsageEvent | (customer_id, event_id) **unique**; meter, quantity, occurred_at, received_at, payload hash; append-only |
| BillingPeriod | subscription, [start, end), state `OPEN -> CLOSING -> INVOICED` |
| Invoice | number (gapless, assigned at finalization), period, state `DRAFT -> FINALIZED` (or `VOID` while draft), type `INVOICE` or `ADJUSTMENT` (debit/credit), totals, `inputs_hash` |
| InvoiceLine | meter / price, segment, quantity, unit-price description, amount_minor, rating explanation (tiers used) |
| RatingRun | which inputs produced which lines (plan version ids, event count, sum per meter) - for audit and re-rating |
| ReconciliationResult | period, customer, meter, raw quantity, invoiced quantity (incl. adjustments), diff, status |

## 5. Key behaviors

**Ingestion** (`POST /v1/events`, single or batch of up to 1,000)
- Idempotency key = (customer_id, event_id). Same key + same payload hash -> `duplicate` (200, not counted).
  Same key + different payload -> `conflict` (409 for single, per-item status for batch).
- Implemented with `INSERT ... ON CONFLICT DO NOTHING` + a check of the stored hash - correct under concurrency without locks.
- `occurred_at` more than 5 min in the future -> rejected. Unknown customer / meter -> rejected per item.
- Events whose period is already invoiced are accepted and marked `late`; they are billed by an adjustment (below).
- Authenticated by a seller API key (header). Ingestion code sits behind an `IngestionPort` (Kafka later = new adapter).

**Billing periods**
- Anniversary billing: period starts on the subscription's anchor day, in UTC. Anchor 31 clamps to the last
  day of shorter months (Jan 31 -> Feb 28/29 -> Mar 31).
- Period close runs on a schedule (injectable `Clock`, so tests control time) after a **grace window**
  (config, default 24 h) for late-arriving events, then rates and **finalizes** the invoice.
- Before close, `GET /v1/customers/{id}/invoices/upcoming` rates the open period on demand ("what will I pay?").

**Subscription lifecycle** (builder-check additions, Claude's calls)
- The first period starts at the subscription start; the anchor day is taken from it.
- Cancel = close the last segment at the cancel time; the final period is billed after the grace window.
- Events for a customer with no active subscription at `occurred_at`, or for a meter that has no price on
  the plan, are stored but flagged `unbilled`, and reconciliation lists them (never silently dropped).
- Adjustment documents take numbers from the same gapless sequence as invoices.
- For `MAX` meters (seats), the total is the max within each segment.

**Rating** (pure function, no I/O: `rate(segments, plan versions, usage totals) -> lines`)
- Usage totals per meter per segment: `SUM` or `MAX` of quantities with `occurred_at` in the segment.
- TIERED (graduated): each unit priced at its own tier. VOLUME: all units at the tier the total lands in.
  PACKAGE: ceil(quantity / block) x block price. FLAT: billed in arrears, prorated by segment length.
- **Plan change mid-period**: usage is split by `occurred_at` into segments; each segment is rated on its own
  plan version, and **tiers restart per segment** (our call - simple to explain, documented as an ADR with
  the alternative "tiers continue across the period"). Flat fees are prorated by seconds in the segment /
  seconds in the period, in integer math.
- Deterministic: same inputs -> identical lines and the same `inputs_hash`.

**Finalization** - one DB transaction: lock the period row, rate, write invoice + lines + RatingRun, take the
next gapless invoice number (row-locked sequence), mark period `INVOICED`. Running close twice (two app
instances, or a retry) produces exactly one invoice.

**Re-rating and late events** - a finalized invoice never changes. `POST /v1/periods/{id}/rerate` (or the
nightly job for periods with late events) rates the period again from raw events and the current correct
plan version, diffs against everything already invoiced for that period, and issues an **ADJUSTMENT**
document for the difference (debit or credit). No difference -> no document.

**Reconciliation** - nightly job and on-demand endpoint: for each invoiced period, raw quantity per meter
(from events) vs quantity billed (invoice + adjustments). Any diff is reported with status `MISMATCH`; the
expected steady state is zero mismatches, and the tests prove it after late events and re-rating.

**Dashboard (React)** - billing-ops user, English only:
customers list -> customer page (subscription + segments, current-period usage per meter, upcoming invoice
with rating explanation) -> invoices list / invoice detail (lines, tiers used, adjustments) -> plans
(create a new version with tiers, see which subscriptions use which version) -> reconciliation report ->
event explorer (search by customer / event id, see duplicate / late flags). Dashboard login: simple
username/password with two roles, `admin` (change plans, rerate) and `viewer`. Deliberately minimal -
security depth is Grand Hotel's story.

**Simulator** - a CLI/script that creates customers on several plans and streams realistic usage
(daily curve, bursts, duplicates, late events, a mid-cycle plan change), so the demo and benchmarks
have believable data.

## 6. Architecture

One deployable Spring Boot app, modules enforced by Spring Modulith (`ApplicationModules.verify()` in a test):

| Module | Owns | Talks to |
|---|---|---|
| `catalog` | meters, plans, plan versions, prices | - |
| `customers` | customers, subscriptions, segments, plan changes | catalog (read) |
| `ingestion` | usage events, idempotency, IngestionPort | customers, catalog (validation) |
| `usage` | totals per segment / meter (queries over events) | ingestion data (read-only) |
| `rating` | the pure pricing engine | none (inputs passed in) |
| `invoicing` | periods, close, finalize, numbering, adjustments, re-rating | customers, usage, rating |
| `reconciliation` | reports | usage, invoicing |
| `web` | REST controllers, API key + dashboard auth | all public module APIs |

Diagrams (Mermaid, in `docs/`): module map, ingestion sequence, period-close sequence, re-rating sequence, ERD.

## 7. Tech stack (Claude's calls)

Java 21, Spring Boot (same major as Grand Hotel), Spring Modulith, Spring Data JPA + plain SQL for
aggregation queries, Flyway, PostgreSQL 16. Tests: JUnit 5, **Testcontainers with real PostgreSQL**
(no H2 - `ON CONFLICT`, row locks and SQL aggregation must be tested on the real DB), **jqwik**
property-based tests for rating, springdoc OpenAPI. Frontend: React 18 + TypeScript strict + Vite +
Tailwind + React Router + Vitest. Docker Compose, k6, GitHub Actions CI, deploy to Railway, MkDocs
Material docs site on GitHub Pages, ADRs in `docs/decisions.md`. Repo gets `CLAUDE.md` + skills
(`verify`, `ship-pr`, `docs-sync`) like Grand Hotel.

## 8. Quality bar and benchmarks

- Property tests: tiered price is monotonic in quantity; volume and tiered agree when there is one tier;
  splitting a period with no plan change rates the same as not splitting (flat fee proration sums back to the full fee within 1 cent per segment).
- Concurrency tests: 8 threads sending the same events -> each counted once; two concurrent closes -> one invoice, gapless numbers.
- End-to-end test: simulator scenario -> close -> late events -> rerate -> reconciliation shows zero mismatches.
- Coverage reported in CI; target 85%+ on `rating`, `invoicing`, `ingestion`.
- k6 benchmarks (Docker, local laptop and Railway), published with method and hardware:
  ingestion throughput (batched and single) with p95/p99, period close time for N customers x M events.
  Targets to beat, not claims: 5,000 events/s batched ingestion; close 1,000 customers with 1M events
  in under 60 s. If a target is missed, the docs say so and what would fix it (e.g. hourly rollup table).

## 9. Delivery

About 2 weeks, one focused step per PR, docs updated in the same PR, CI green before merge:
skeleton + CI -> catalog -> customers/subscriptions -> ingestion -> usage totals -> rating engine ->
period close + finalization -> re-rating + adjustments -> reconciliation -> dashboard -> simulator ->
benchmarks -> deploy + demo video -> case-study README. The detailed plan comes next (writing-plans).

## 10. Left to the builder

Package names, exact endpoint payload shapes beyond what is above, UI layout and styling, index design
(must be justified by the benchmark), scheduler mechanism (Spring `@Scheduled` with a DB lock is fine).

## 11. Claude's calls for Sami to check

1. Anniversary billing (not calendar month), all period math in UTC, anchor-day clamping.
2. Tiers restart per plan segment on a mid-cycle change.
3. Flat fees billed in arrears (not in advance), prorated by seconds.
4. Unit prices in micro-dollars, rounding once per line, half away from zero.
5. Late events and price corrections -> adjustment documents; finalized invoices never change.
6. Grace window 24 h before an invoice finalizes.
7. Single currency (USD), single seller, English-only UI, minimal dashboard auth.
8. Real PostgreSQL in tests (Testcontainers) instead of H2.
