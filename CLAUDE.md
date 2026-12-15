# Usage-Based Billing Engine

A SaaS usage-based billing backend (API calls, storage, seats) built with telecom-grade rigor: no event
counted twice, versioned prices that can be corrected and re-rated, prorated mid-cycle plan changes, and
a reconciliation report that proves usage = invoiced. Portfolio project, owner: Sami (GitHub `samiba10`).
Design: `docs/superpowers/specs/2026-12-09-usage-billing-engine-design.md`.
Plan 1 (billing core): `docs/superpowers/plans/2026-12-09-billing-core.md`.
Plan 2 (dashboard, simulator, benchmarks, deploy): `docs/superpowers/plans/2026-12-14-dashboard-simulator-deploy.md`.
Built in the open from Dec 2026. Dates stay truthful: no backdating, no history rewriting.

## Working with Sami
- Explain plans and steps to Sami in **Hebrew**. Code, comments, commits, PRs and docs stay in **English**.
- One step per PR. When a step is done, say what the next step is.
- Every step updates the docs in the same commit (`docs-sync`). Docs are never "later".

## Stack
Java 21, Spring Boot 4.0.9, Spring Modulith 2.0.x (BOM), Spring Data JPA + `JdbcClient` for aggregation
SQL, Flyway, PostgreSQL 16, Spring Security, springdoc-openapi 3.0.0, JUnit 5, Testcontainers
(`@ServiceConnection`), jqwik 1.9.x, JaCoCo 0.8.12, Docker Compose, GitHub Actions, MkDocs Material.
Dashboard (`frontend/`): React 18, TypeScript `strict`, Vite, Tailwind CSS 4, React Router 7, Vitest + Testing
Library; served by the app from `classpath:/static` (ADR-12).
Simulator (`simulator/`): TypeScript run directly by Node 22 (type stripping, no build), Vitest; REST only.

## Modules
One Spring Boot app, base package `io.github.samiba10.billing`. Each module's public API is its top-level
package; internals live in `<module>.internal`. Other modules call only the top-level API package and
react to each other through Spring application events (`@ApplicationModuleListener`).
`ModularityTest` (`ApplicationModules.verify()`) enforces this.

| Package | Owns | May call |
|---|---|---|
| `shared` | `Money`, `Hashing`, `ApiError`, `DomainException`, `GlobalExceptionHandler`, `Clock` bean | - |
| `catalog` | meters, plans, plan versions, prices, price corrections | `shared` |
| `customers` | customers, subscriptions, segments, plan changes, billing calendar | `catalog` (read) |
| `ingestion` | usage events, idempotency, API key, `IngestionPort` | `customers`, `catalog` (validation) |
| `usage` | usage totals per segment and meter (queries over events) | ingestion data (read-only), `catalog` (aggregation), `customers` (exists) |
| `rating` | the pure pricing engine, no I/O | none (inputs passed in) |
| `invoicing` | periods, close, finalize, document numbers, adjustments, re-rating | `customers`, `usage`, `rating` |
| `reconciliation` | usage vs invoiced reports | `usage`, `invoicing` |
| `web` | security config, OpenAPI config, `/v1/me`, SPA forwarding | all public module APIs |

## Commands
```bash
mvn -B -ntp verify                       # all tests + JaCoCo (Docker must be running: Testcontainers)
mvn -B -ntp -Dtest=<Class> test          # one test class
docker compose up --build -d             # Postgres + app on :8080
make test / make up / make down          # same, through the Makefile
make docs                                # docs site on :8000 (or: mkdocs serve)
make ui                                  # dashboard dev server on :5173, proxies /v1 to :8080
cd frontend && npm run typecheck && npm test && npm run build   # dashboard checks (CI job `frontend`)
cd simulator && npm run typecheck && npm test                     # simulator checks (CI job `simulator`)
make simulate ARGS="--customers 50 --days 45 --seed 42 --settle"  # seeded run against :8080
make bench                               # k6 benchmarks -> bench/results/<date>-<host>.json (docs/benchmarks.md)
```
Dev users (HTTP Basic): `admin` / `admin-dev-password`, `viewer` / `viewer-dev-password`.
Profile `prod` (Railway, `docs/deploy.md`): secrets only from the environment, `ProdSettingsCheck` refuses to start
without them; deploys run from `.github/workflows/deploy.yml` after CI passes on `main`.
Ingestion: `X-Api-Key: dev-ingestion-key`. Tests control time with `MutableClock` (`@Import(TestClockConfig.class)`).

## Rules that must not break
- Money: `BIGINT` minor units (cents). Unit prices: `BIGINT` micro-dollars (1 USD = 1,000,000; 1 cent = 10,000 micros).
- Line totals computed exactly in micros, rounded **once per line** to cents, **half away from zero**. `Math.multiplyExact` / `addExact`; overflow throws, never wraps. No `float`/`double`/`BigDecimal` in money or quantity code paths.
- Quantities: `BIGINT`, meter base unit, `>= 0`.
- All instants UTC (`Instant`, `timestamptz`); periods and segments are half-open `[from, to)`.
- Time comes from an injected `java.time.Clock` bean; no `Instant.now()` outside it.
- Anniversary billing; anchor day 29-31 clamps to the last day of shorter months.
- Grace window default `PT24H` (`billing.invoicing.grace`). Future-event tolerance `PT5M` (`billing.ingestion.future-tolerance`). Batch max 1,000 events.
- Idempotency key `(customer_id, event_id)`. Same key + same payload hash = `DUPLICATE`; different payload = `CONFLICT`.
- Finalized invoices are immutable. Corrections only through `ADJUSTMENT` documents. Invoice and adjustment numbers share one gapless sequence: `INV-000001`.
- Tiers restart per segment. Flat fees billed in arrears, prorated by seconds.
- Single currency `USD`; single seller.
- Tests run on real PostgreSQL via Testcontainers (no H2).
- Follow `CLAUDE.md` and the repo skills from Task 0: `verify` before claiming done, `money-review` on any money change, `billing-scenario-test` for integration tests, `new-migration` for schema changes, `docs-sync` + `ship-pr` to finish.
- Every task: docs updated in the same commit (`docs/changelog.md` row + the docs the change touches); conventional commits; one PR per task; CI green before merge. Dates truthful, no history rewriting.

## Workflow
- Branch from `main` as `<type>/<topic>`; conventional commits with the module as scope
  (`feat(rating): ...`, `fix(ingestion): ...`, `docs: ...`).
- CI (`.github/workflows/ci.yml`) must be green; PRs are squash-merged by Sami.
- Architecture decisions and trade-offs go in `docs/decisions.md` as ADRs; every step adds a row to
  `docs/changelog.md`.
- Skills in `.claude/skills/`:
  - `verify` - run the checks CI runs before saying a change is done; report real numbers.
  - `ship-pr` - take a verified change from branch to PR.
  - `docs-sync` - decide which docs, diagrams and numbers a change must update, in the same commit.
  - `money-review` - review any change to amounts, prices, quantities or rounding before committing.
  - `billing-scenario-test` - write an integration test for a billing flow with controlled time.
  - `new-migration` - add a database change safely (Flyway, append-only).
