# Usage-Based Billing Engine

A backend for SaaS usage-based billing (API calls, storage, seats) that applies telecom billing discipline:

- **No event counted twice** - ingestion is idempotent on `(customer, event id)`.
- **Prices can be corrected** - plan versions are immutable; a correction re-rates the period and issues an adjustment document.
- **Mid-cycle plan changes are prorated** - a subscription is split into segments.
- **Invoices are gapless and final** - numbers `INV-000001`, `INV-000002`, ...; finalized invoices never change.
- **Reconciliation** proves usage = invoiced, per customer and meter.

Status: in progress since Dec 2026, built one step per PR. See the [changelog](changelog.md).

## Run it

```bash
make test     # all tests + coverage (needs Docker: Testcontainers starts PostgreSQL 16)
make up       # PostgreSQL + app -> http://localhost:8080/swagger-ui.html
```

Dev users: `admin` / `admin-dev-password` (read and write), `viewer` / `viewer-dev-password` (read only).
The deployed app uses its own passwords ([Deploy](deploy.md)).
Usage events: `POST /v1/events` with `X-Api-Key: dev-ingestion-key` (dev only).
