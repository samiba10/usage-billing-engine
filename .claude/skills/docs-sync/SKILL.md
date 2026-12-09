---
name: docs-sync
description: Decide which docs, diagrams and numbers a change must update, in the same commit.
---

# Keep the docs in sync

Docs ship in the same commit as the change they describe. Never "later".

## Change -> doc

| Change | Update |
|---|---|
| Anything | `docs/changelog.md` - one row: step, code, docs (always) |
| A trade-off or a choice between options | `docs/decisions.md` - a new ADR (context, decision, consequences) |
| Module boundaries, new entity or table | `docs/architecture.md` - module map and ERD |
| Money units, rounding | `docs/money.md` |
| Meters, plans, versions, prices, corrections | `docs/catalog.md` |
| Subscriptions, segments, billing calendar, periods | `docs/billing-periods.md` |
| Event ingestion, idempotency, API key | `docs/ingestion.md` |
| Usage totals | `docs/usage.md` |
| The rating engine | `docs/rating.md` |
| Close, finalize, numbering, upcoming invoice | `docs/invoicing.md` |
| Re-rating and adjustment documents | `docs/rerating.md` |
| Reconciliation | `docs/reconciliation.md` |
| Any endpoint, request, response or error code | `docs/api.md` |
| Tests, coverage, test approach | `docs/testing.md` |
| Commands, stack, rules | `CLAUDE.md` and the README |

## Rules
- Diagrams in **Mermaid** only (module map, sequences, ERD), so they diff and render on the docs site.
- Numbers (test counts, coverage, latencies, throughput) only from a real run in this session. Never estimate.
- A new page goes into the `nav` of `mkdocs.yml`; check with `mkdocs build --strict`.
- Dates are the real dates of the work.
