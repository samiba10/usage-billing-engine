# Usage-Based Billing Engine

[![CI](https://github.com/samiba10/usage-billing-engine/actions/workflows/ci.yml/badge.svg)](https://github.com/samiba10/usage-billing-engine/actions/workflows/ci.yml)

A backend for SaaS usage-based billing (API calls, storage, seats) built with telecom-grade rigor:
no event counted twice, versioned prices that can be corrected and re-rated, prorated mid-cycle plan
changes, gapless invoice numbers, and a reconciliation report that proves usage = invoiced.

**Status:** in progress since Dec 2026. The billing core (Plan 1) is complete; a dashboard, simulator and
deploy are being built now (see [the changelog](docs/changelog.md) and
[Plan 2](docs/superpowers/plans/2026-12-14-dashboard-simulator-deploy.md)).

## What works so far

- **Catalog**: meters (SUM / MAX), plans with immutable numbered versions, five price types (flat, per unit,
  tiered, volume, package), corrections linked both ways.
- **Customers**: subscriptions with anniversary billing periods in UTC, mid-cycle plan changes, cancellations.
- **Ingestion**: idempotent usage events (`DUPLICATE` / `CONFLICT` by payload hash), batches of up to 1,000,
  API key.
- **Rating**: a pure engine - exact micro-dollar math, rounded once per line, tiers restart per segment, flat
  fees prorated by the second; property-tested.
- **Invoicing**: periods close after a 24-hour grace window into invoices with gapless numbers
  (`INV-000001`, proven under concurrency); an upcoming-invoice preview; finalized documents are immutable.
- **Re-rating**: late events and price corrections are billed as adjustment documents, never by editing.
- **Reconciliation**: a nightly report per period and meter - `OK`, `MISMATCH` or `UNBILLED`.
- **Dashboard**: a React app served by the app at http://localhost:8080 - customers with their usage and
  upcoming invoice, invoices with every adjustment of a period, re-rating and reconciliation, plan
  versions with a price editor that sends exact micro-dollars, and an event explorer that flags duplicate,
  late and unbilled events; role-aware (viewer reads, admin acts) ([Dashboard](docs/dashboard.md)).
- **Simulator**: a seeded CLI that builds 50 customers and 45 days of traffic (bursts, plan changes,
  retried batches, late events) through the REST API, then re-rates and reconciles: 164,530 events, 0
  mismatches; the same seed again is all `DUPLICATE` ([Simulator](docs/simulator.md)).
- **Benchmarks**: k6 against the real app and PostgreSQL (4 vCPUs, one machine): 11,376 events/s in batches
  of 1,000 (target 5,000) and 1,000 periods with 1,000,000 events closed in 7.2 s (target 60 s)
  ([Benchmarks](docs/benchmarks.md)).
- **Proof**: 163 tests on real PostgreSQL, 97% line coverage, including an end-to-end run of three customers
  over two months ([Testing](docs/testing.md)).

## Run it

Needs Java 21, Maven 3.9+ and Docker (Node 22.18+ for the dashboard and the simulator).

```bash
make test     # all tests + coverage (Testcontainers starts PostgreSQL 16)
make up       # PostgreSQL + app in Docker -> http://localhost:8080 (dashboard + API)
make ui       # dashboard dev server with hot reload -> http://localhost:5173
make simulate ARGS="--settle"   # seeded customers and usage against :8080, then re-rate + reconcile
make down
make docs     # docs site on http://localhost:8000
```

- Health: `GET /actuator/health`
- API docs: http://localhost:8080/swagger-ui.html

Dev users (HTTP Basic, dev only - change them for any real deploy):

| User | Password | Can |
|---|---|---|
| `admin` | `admin-dev-password` | read and change everything |
| `viewer` | `viewer-dev-password` | read only (`GET /v1/**`) |

Usage events: `POST /v1/events` with header `X-Api-Key: dev-ingestion-key` (dev only; set `INGESTION_API_KEY`).

Deployed with `SPRING_PROFILES_ACTIVE=prod`, the app refuses to start until every secret is set: database,
BCrypt password hashes, an ingestion key that is not the dev one ([Deploy](docs/deploy.md)).

## Docs

- [Design](docs/superpowers/specs/2026-12-09-usage-billing-engine-design.md)
- [Architecture](docs/architecture.md) and [decisions (ADRs)](docs/decisions.md)
- Features: [money](docs/money.md), [catalog](docs/catalog.md), [billing periods](docs/billing-periods.md),
  [ingestion](docs/ingestion.md), [usage](docs/usage.md), [rating](docs/rating.md),
  [invoicing](docs/invoicing.md), [re-rating](docs/rerating.md), [reconciliation](docs/reconciliation.md),
  [dashboard](docs/dashboard.md)
- [Simulator](docs/simulator.md), [benchmarks](docs/benchmarks.md), [deploy](docs/deploy.md)
- [API](docs/api.md), [testing](docs/testing.md), [changelog](docs/changelog.md)
