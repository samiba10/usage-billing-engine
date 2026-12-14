# Usage-Based Billing Engine

[![CI](https://github.com/samiba10/usage-billing-engine/actions/workflows/ci.yml/badge.svg)](https://github.com/samiba10/usage-billing-engine/actions/workflows/ci.yml)

A backend for SaaS usage-based billing (API calls, storage, seats) built with telecom-grade rigor:
no event counted twice, versioned prices that can be corrected and re-rated, prorated mid-cycle plan
changes, gapless invoice numbers, and a reconciliation report that proves usage = invoiced.

**Status:** in progress since Dec 2026. The project skeleton is in place; billing features land one step
at a time (see [the changelog](docs/changelog.md) and [the plan](docs/superpowers/plans/2026-12-09-billing-core.md)).

## Run it

Needs Java 21, Maven 3.9+ and Docker.

```bash
make test     # all tests + coverage (Testcontainers starts PostgreSQL 16)
make up       # PostgreSQL + app in Docker -> http://localhost:8080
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

## Docs

- [Design](docs/superpowers/specs/2026-12-09-usage-billing-engine-design.md)
- [Architecture](docs/architecture.md) and [decisions (ADRs)](docs/decisions.md)
