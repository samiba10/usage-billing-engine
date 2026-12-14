# Dashboard, Simulator, Benchmarks and Deploy Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the finished billing core (Plan 1) usable and provable: a React dashboard for a billing-ops person, a simulator that produces believable data, measured k6 benchmarks, a live Railway deploy, and a case-study README.

**Architecture:** One deployable. The React app lives in `frontend/`, is built in a Docker stage and served by Spring Boot from `classpath:/static` (same origin, no CORS, the existing HTTP Basic users). New read endpoints stay inside the module that owns the data. The simulator (`simulator/`) and the benchmark harness (`bench/`) are outside the app and talk to it only through its REST API (plus SQL for bulk benchmark seeding).

**Tech Stack:** Backend as in Plan 1. Frontend: React 18, TypeScript (strict), Vite, Tailwind CSS, React Router, Vitest + Testing Library, Playwright for the end-to-end smoke and screenshots. Simulator: TypeScript run directly by Node 22 (type stripping), Vitest. k6. Railway. MkDocs Material on GitHub Pages.

**Spec:** `docs/superpowers/specs/2026-12-09-usage-billing-engine-design.md` (sections 5 Dashboard and Simulator, 7, 8 benchmarks, 9 delivery). Plan 1: `docs/superpowers/plans/2026-12-09-billing-core.md`.

Task numbers continue from Plan 1 (11-20), so changelog rows stay unique.

## Calls for Sami to check

1. **One deployable**: the SPA is served by Spring Boot, not a separate static host. One Railway service, one URL, no CORS.
2. **Dashboard login = the Task 1 users** over HTTP Basic, kept in `sessionStorage` for the tab (closed tab = logged out). API answers 401 to the dashboard without `WWW-Authenticate`, so the browser never shows its own login box.
3. **Duplicate flag needs a counter**: today a duplicate delivery leaves no trace. V8 adds `usage_events.duplicate_count`, incremented on every `DUPLICATE`.
4. **Simulator in TypeScript**, not Java: no new JVM module, and it shares the language of the dashboard and k6.
5. **Close benchmark seeds 1M events with SQL** (`generate_series`), not through the API: seeding through the API would take minutes and measure ingestion again. Customers and subscriptions are still created through the API, so periods open the normal way.
6. **Public demo = read-only viewer** with published credentials; admin and the ingestion key stay secret (Railway variables).
7. **Only Sami can**: create the Railway account/project and the `RAILWAY_TOKEN` secret, enable GitHub Pages, run `make bench` on the Mac, and record the demo video. Each task says where.

## Global Constraints

- React 18 + TypeScript `strict` + Vite + Tailwind + React Router + Vitest (spec section 7). English-only UI.
- Two roles: `ADMIN` (change plans, rerate, finalize, run reconciliation) and `VIEWER` (read). Admin-only controls are hidden for viewers, and the API still enforces it (403).
- Money stays integer in the UI: amounts are integer cents, prices integer micro-dollars. No floating-point arithmetic in formatting or parsing (`lib/money.ts` works on digit strings and integers). Amounts beyond `Number.MAX_SAFE_INTEGER` cents are shown as an error, never rounded.
- Every number in README and docs comes from a real run, with the method and hardware next to it. Targets (5,000 events/s batched ingestion; close 1,000 customers with 1M events in under 60 s) are targets, not claims; a miss is published with what would fix it.
- Backend rules from Plan 1 still hold (module boundaries via `ModularityTest`, Flyway append-only, real PostgreSQL in tests, `Clock` bean, no float near money).
- Every task: tests first, `mvn -B -ntp verify` + `npm test` / `npm run build` where touched + `mkdocs build --strict` green, docs and changelog row in the same commit, one PR, CI green, Sami merges. Dates truthful.
- Secrets never in the repo: Railway variables and GitHub secrets only.

## Review Focus

1. **Wrong password in the dashboard** -> an inline "Wrong username or password", never the browser's native Basic-auth box. Pinned in Task 11 (`unauthorizedApiCallHasNoBasicChallenge`).
2. **Refreshing a deep link** (`/customers/42`, `/invoices/INV-000003`) -> the SPA loads, not a Spring 404. Pinned in Task 11 (`deepLinksServeTheSpa`).
3. **Credits and small amounts** -> `-$0.60`, `$0.05`, `$1,234,567.89`; a price of 400µ shows `$0.0004`. Pinned in Task 13 (`money.test.ts`).
4. **Typing a sub-cent price** `0.0004` or `0.29` in the plan editor -> exactly 400 / 290,000 micros (no `0.28999...`); 7 decimals or a negative value is refused. Pinned in Task 15 (`parseDollarsToMicros`).
5. **Re-running the simulator with the same seed** -> every event comes back `DUPLICATE`, nothing is counted twice, existing customers are reused. Pinned in Task 17 (`sameSeedSameEventIds` + the documented re-run).

---

## File structure

```
frontend/                      Vite app (package.json, vite.config.ts, tailwind.config.ts, tsconfig.json)
  src/main.tsx, App.tsx        routes
  src/api/client.ts            fetchJson + ApiError; Basic header; X-Requested-With
  src/api/types.ts             TS mirrors of the backend records used by the UI
  src/auth/AuthContext.tsx     login / logout / role, sessionStorage
  src/lib/money.ts             formatCents, formatMicros, parseDollarsToMicros
  src/components/              Layout, Table, StatusBadge, AdminOnly, ErrorBox
  src/pages/                   Login, Customers, Customer, Invoices, Invoice, Plans, Plan, Reconciliation, Events
  e2e/                         Playwright smoke + screenshots
simulator/                     src/{random,usage,scenario,api,cli}.ts, tests
bench/                         k6/{ingest-batch,ingest-single,close}.js, seed-close.sql, seed-close.ts, run.sh
src/main/java/.../web/         MeController, SpaForwardingController, SecurityConfig (entry point)
.github/workflows/             ci.yml (+ frontend, simulator, e2e jobs), deploy.yml, docs.yml
docs/                          dashboard.md, simulator.md, benchmarks.md, deploy.md, demo.md
```

---

### Task 11: Dashboard foundation - login, layout, hosting

**Files:**
- Create: `frontend/**` (scaffold, `src/api/client.ts`, `src/auth/AuthContext.tsx`, `src/pages/Login.tsx`, `src/components/{Layout,AdminOnly,ErrorBox}.tsx`, `src/App.tsx`), `web/MeController.java`, `web/SpaForwardingController.java`
- Modify: `web/SecurityConfig.java`, `Dockerfile` (node stage), `.dockerignore`, `.github/workflows/ci.yml` (job `frontend`), `Makefile` (`ui`), `CLAUDE.md`, `README.md`
- Test: `web/MeControllerTest.java`, `web/SpaHostingTest.java`, `frontend/src/api/client.test.ts`, `frontend/src/auth/AuthContext.test.tsx`

**Interfaces:**
- Produces (backend): `GET /v1/me` -> `record Me(String username, String role)` (`role` = `ADMIN` | `VIEWER`); 401 without `WWW-Authenticate` when the request has `X-Requested-With: XMLHttpRequest`; any GET path without a dot outside `/v1`, `/actuator`, `/v3`, `/swagger-ui` forwards to `/index.html`; static assets public.
- Produces (frontend): `fetchJson<T>(path: string, init?: RequestInit): Promise<T>` throws `ApiError { status: number; code: string; message: string }`; `useAuth(): { user: Me | null; login(u: string, p: string): Promise<void>; logout(): void; isAdmin: boolean }`; `<AdminOnly>` renders children only for admins; routes `/login`, `/customers`, `/customers/:id`, `/invoices`, `/invoices/:number`, `/plans`, `/plans/:code`, `/reconciliation`, `/events` (placeholders until Tasks 13-16).

- [ ] **Step 1: Write the failing backend tests**
  - `MeControllerTest.adminAndViewerSeeTheirRole`: admin -> `{"username":"admin","role":"ADMIN"}`; viewer -> `VIEWER`; no auth -> 401.
  - `MeControllerTest.unauthorizedApiCallHasNoBasicChallenge`: wrong password + `X-Requested-With: XMLHttpRequest` -> 401, no `WWW-Authenticate` header; same without the header -> `WWW-Authenticate: Basic ...` (curl and Swagger keep working).
  - `SpaHostingTest.deepLinksServeTheSpa`: `GET /customers/42` and `/invoices/INV-000003` without auth -> 200 `text/html` containing `<div id="root">`; `GET /v1/nope` as admin -> 404 JSON, not HTML; `GET /assets/missing.js` -> 404. (The test puts a minimal `index.html` under `src/test/resources/static/`.)
- [ ] **Step 2: Run** `mvn -B -ntp -Dtest='MeControllerTest,SpaHostingTest' test` -> FAIL.
- [ ] **Step 3: Implement** `Me`, `MeController`, an `AuthenticationEntryPoint` in `SecurityConfig` (no challenge for XHR), `SpaForwardingController` (`@GetMapping("/{path:[^.]*}", "/{a:^(?!v1|actuator|v3|swagger-ui)[^.]*}/**")` -> `forward:/index.html`), `permitAll` for `/`, `/index.html`, `/assets/**` and SPA routes.
- [ ] **Step 4: Write the failing frontend tests**
  - `client.test.ts`: sends `Authorization: Basic YWRtaW46eA==` for `admin`/`x` and `X-Requested-With: XMLHttpRequest`; a `{"code":"grace_not_elapsed",...}` 409 becomes `ApiError{status:409, code:"grace_not_elapsed"}`; a non-JSON 500 becomes `ApiError{status:500, code:"unknown"}`.
  - `AuthContext.test.tsx`: `login` calls `/v1/me` and stores the credentials in `sessionStorage`; a 401 rejects with "Wrong username or password" and stores nothing; `logout` clears `sessionStorage`; `isAdmin` is false for `VIEWER`.
- [ ] **Step 5: Run** `cd frontend && npm test` -> FAIL. **Implement** scaffold (`npm create vite` react-ts, strict tsconfig, Tailwind, React Router), client, auth context, login page, layout with nav and the signed-in user/role, protected routes (unauthenticated -> `/login`, back to the requested page after login).
- [ ] **Step 6: Hosting**: `Dockerfile` gets a `node:22` stage running `npm ci && npm run build`, copying `frontend/dist` into the Maven stage at `src/main/resources/static`; `vite.config.ts` proxies `/v1` to `http://localhost:8080` for `make ui` (dev server on :5173). CI job `frontend`: `npm ci`, `npm run typecheck`, `npm test`, `npm run build`.
- [ ] **Step 7: Verify** `mvn -B -ntp verify`, `npm test && npm run build`, `docker compose up --build -d` then `curl -s localhost:8080/customers/1` returns the SPA and login works in a Playwright check (screenshot to the scratchpad, not the repo).
- [ ] **Step 8: Commit** `feat(web): dashboard foundation - login, layout, SPA hosting` (+ `docs/dashboard.md` (how to run, auth model, routes), `docs/architecture.md` security table, ADR-12 SPA served by the app, changelog row 11, nav) -> PR.

---

### Task 12: Endpoints the dashboard needs

**Files:**
- Modify: `catalog/internal/CatalogController.java` (+ `CatalogApi.plans()`), `customers/CustomersApi.java` + `customers/internal/{SubscriptionService,CustomersController,CustomersRepositories}.java`, `invoicing/internal/{InvoicesController,InvoicingService,DocumentRepository}.java`, `invoicing/InvoicingApi.java`
- Create: `usage/internal/UsageController.java`
- Test: `catalog/internal/CatalogControllerTest.java`, `customers/internal/CustomersControllerTest.java`, `usage/UsageControllerTest.java`, `invoicing/InvoiceListTest.java`

**Interfaces:**
- Produces:
  - `GET /v1/plans` -> `List<PlanSummary>`; `record PlanSummary(String code, String name, int versions)`; `CatalogApi.plans() -> List<PlanSummary>` (by code).
  - `GET /v1/segments?planVersionId=` -> `List<SegmentView>` (which subscriptions use a version, open ones first); `CustomersApi.segmentsUsingVersion(long planVersionId) -> List<SegmentView>`.
  - `GET /v1/customers/{id}/usage?from=&to=` -> `UsageTotals` (404 `customer_not_found`, 400 `validation_failed` if `from >= to` or missing).
  - `GET /v1/invoices` without `customerId` -> newest documents first, `?limit=` 1..500, default 100 (`InvoicingApi.latestDocuments(int limit)`); with `customerId` unchanged.
  - `GET /v1/customers/{id}/periods` -> `List<PeriodRef>` newest first (`InvoicingApi.periodsOfCustomer(long customerId)`).
  - Job triggers (ADMIN), for the dashboard's "Run now" buttons, the simulator and the benchmarks: `POST /v1/periods/close-due` -> `record JobRun(int count, long millis)` (`closeDue(clock.instant())`, timed); `POST /v1/periods/rerate-due` -> `JobRun` (re-rates every `periodsNeedingRerate()`, count = adjustments issued).

- [ ] **Step 1: Write the failing tests**: `plansListsCodesWithVersionCounts` (2 versions -> `versions: 2`); `segmentsUsingAVersion` (2 subscriptions on v1, one moved to v2 -> v1 lists both segments, v2 lists one); `usageForARange` (events 100 + 200 api_calls in range, 50 outside -> `{"byMeter":{"api_calls":300},"eventCount":2}`; `from == to` -> 400); `latestDocumentsNewestFirst` (3 invoices -> numbers descending; `limit=2` -> 2; `limit=0` -> 400); `periodsOfACustomer` (after January closes -> February OPEN first, January INVOICED second); viewer can read all of them; `closeDueRunsTheJob` (two due periods -> `count: 2`, `millis >= 0`; nothing due -> `count: 0`; viewer -> 403); `rerateDueIssuesAdjustments` (a late event -> `count: 1`, then `count: 0`).
- [ ] **Step 2: Run** -> FAIL. **Step 3: Implement.** **Step 4: Run** `mvn -B -ntp verify` -> PASS; `ModularityTest` green.
- [ ] **Step 5: Commit** `feat(web): endpoints for the dashboard` (+ `docs/api.md`, changelog row 12) -> PR.

---

### Task 13: Customer screens

**Files:**
- Create: `frontend/src/lib/money.ts`, `frontend/src/api/types.ts` (Customer, Subscription, Segment, Invoice, InvoiceLine, PeriodRef, UsageTotals), `frontend/src/pages/{Customers,Customer}.tsx`, `frontend/src/components/{Table,StatusBadge}.tsx`
- Test: `frontend/src/lib/money.test.ts`, `frontend/src/pages/Customers.test.tsx`, `frontend/src/pages/Customer.test.tsx`

**Interfaces:**
- Consumes: Task 11 `fetchJson`, `useAuth`; Task 12 endpoints; Plan 1 `GET /v1/customers`, `GET /v1/customers/{id}`, `GET /v1/customers/{id}/invoices/upcoming`.
- Produces: `formatCents(cents: number): string`, `formatMicros(micros: number): string` (used by Tasks 14-16).

- [ ] **Step 1: Write the failing tests**
  - `money.test.ts`: `formatCents(-60)` = `-$0.60`; `formatCents(5)` = `$0.05`; `formatCents(0)` = `$0.00`; `formatCents(123456789)` = `$1,234,567.89`; `formatCents(2 ** 53)` throws; `formatMicros(400)` = `$0.0004`; `formatMicros(49_000_000)` = `$49.00`; `formatMicros(1_000)` = `$0.001`.
  - `Customers.test.tsx`: renders one row per customer (external ref, name), a filter box narrows by ref or name, a row links to `/customers/:id`.
  - `Customer.test.tsx` (API mocked with `vi.mock`): shows the subscription with its segments (plan version, from, to or "open"); current-period usage per meter from `/usage` over the open period; the upcoming invoice lines with amount and the rating explanation (`0-999 x 1000 @ 0µ; ...`) and the total `$60.50` for 6050 cents; a 404 `no_open_period` shows "No open billing period" instead of the invoice.
- [ ] **Step 2: Run** `npm test` -> FAIL. **Step 3: Implement** (integer-only formatting: split on 100 / 1,000,000 with `Math.trunc` on integers and string padding). **Step 4: Run** -> PASS; `npm run build`.
- [ ] **Step 5: Commit** `feat(dashboard): customers list and customer page` (+ `docs/dashboard.md` screens, changelog row 13) -> PR.

---

### Task 14: Invoices, adjustments, re-rating and reconciliation screens

**Files:**
- Create: `frontend/src/pages/{Invoices,Invoice,Reconciliation}.tsx`
- Test: `frontend/src/pages/{Invoices,Invoice,Reconciliation}.test.tsx`

**Interfaces:**
- Consumes: `GET /v1/invoices[?customerId]`, `GET /v1/invoices/{number}`, `GET /v1/periods/{id}/documents`, `POST /v1/periods/{id}/rerate` (201/204), `POST /v1/periods/{id}/finalize`, `GET /v1/reconciliation?status=`, `POST /v1/reconciliation/run`; `formatCents`.

- [ ] **Step 1: Write the failing tests**
  - `Invoices.test.tsx`: rows show number, type badge (`INVOICE` / `ADJUSTMENT`), customer, period, total (`-$0.60` for a credit); filter by type.
  - `Invoice.test.tsx`: lines with quantity, amount and explanation; the period's other documents listed with links ("Adjustments: INV-000002 +$0.50, INV-000003 -$0.60", period total `$60.40`); as admin a "Re-rate period" button: 201 -> navigates to the new adjustment, 204 -> "Nothing changed - no document issued"; as viewer no button.
  - `Reconciliation.test.tsx`: rows with raw / billed / diff and status badge; status filter; summary "0 mismatches" when none; admin "Run now" posts and refreshes; a 403 (viewer forced) shows "Admins only", not a crash.
- [ ] **Step 2: Run** -> FAIL. **Step 3: Implement.** **Step 4: Run** -> PASS; build.
- [ ] **Step 5: Commit** `feat(dashboard): invoices, adjustments and reconciliation` (+ docs, changelog row 14) -> PR.

---

### Task 15: Plan screens and the version editor

**Files:**
- Create: `frontend/src/pages/{Plans,Plan}.tsx`, `frontend/src/components/PriceEditor.tsx`
- Modify: `frontend/src/lib/money.ts` (+ `parseDollarsToMicros`)
- Test: `frontend/src/lib/money.test.ts`, `frontend/src/components/PriceEditor.test.tsx`, `frontend/src/pages/Plan.test.tsx`

**Interfaces:**
- Consumes: `GET /v1/plans`, `GET /v1/plans/{code}/versions`, `POST /v1/plans/{code}/versions`, `POST /v1/plans/{code}/versions/{n}/corrections`, `GET /v1/segments?planVersionId=`, `GET /v1/meters`.
- Produces: `parseDollarsToMicros(input: string): number` (throws `Error` with a user message).

- [ ] **Step 1: Write the failing tests**
  - `parseDollarsToMicros`: `"0.0004"` -> 400; `"0.29"` -> 290000; `"49"` -> 49000000; `"1,234.5"` -> 1234500000; `"1.2345678"` throws "At most 6 decimals"; `"-1"` and `"abc"` throw.
  - `PriceEditor.test.tsx`: adding a TIERED price with tiers `0-1000 @ 0`, `1000-10000 @ 0.001`, `10000+ @ 0.0005` submits `{"type":"TIERED","meterCode":"api_calls","tiers":[{"fromQty":0,"toQty":1000,"unitPriceMicros":0},{"fromQty":1000,"toQty":10000,"unitPriceMicros":1000},{"fromQty":10000,"toQty":null,"unitPriceMicros":500}]}`; a gap between tiers is shown before submit; a 400 `invalid_plan` from the server shows its message.
  - `Plan.test.tsx`: versions listed with effective-from, locked flag, "corrected by v3" link, prices with tiers in dollars; per version the subscriptions using it (customer links); viewer sees no "New version" / "Correct" buttons.
- [ ] **Step 2: Run** -> FAIL. **Step 3: Implement** (`parseDollarsToMicros` on the digit string: split at `.`, pad to 6, `Number` of an integer string, `Number.isSafeInteger` check). **Step 4: Run** -> PASS; build.
- [ ] **Step 5: Commit** `feat(dashboard): plans, versions and the price editor` (+ docs, changelog row 15) -> PR.

---

### Task 16: Event explorer with duplicate, late and unbilled flags

**Files:**
- Create: `db/migration/V8__event_duplicate_count.sql`, `usage/UsageEventView.java`, `reconciliation/ExplorerEvent.java`, `reconciliation/internal/EventExplorer.java`, `reconciliation/internal/EventExplorerController.java`, `frontend/src/pages/Events.tsx`
- Modify: `ingestion/internal/{UsageEventRepository,IngestionService}.java`, `usage/UsageApi.java` + `usage/internal/UsageQueries.java`, `invoicing/InvoicingApi.java` + impl
- Test: `ingestion/IngestionServiceTest.java`, `ingestion/ConcurrentIngestionTest.java`, `reconciliation/EventExplorerTest.java`, `frontend/src/pages/Events.test.tsx`

**Interfaces:**
- Produces:
  - V8: `alter table usage_events add column duplicate_count integer not null default 0`; a `DUPLICATE` increments it in the same statement path (`update ... set duplicate_count = duplicate_count + 1 where customer_id = ? and event_id = ?`). `CONFLICT` does not.
  - `record UsageEventView(String eventId, String meterCode, long quantity, Instant occurredAt, Instant receivedAt, int duplicateCount)`; `UsageApi.events(long customerId, String eventIdPrefix, int limit) -> List<UsageEventView>` (newest `occurredAt` first; prefix may be empty).
  - `InvoicingApi.periodContaining(long subscriptionId, Instant at) -> Optional<PeriodRef>`.
  - `record ExplorerEvent(String eventId, String meterCode, long quantity, Instant occurredAt, Instant receivedAt, int duplicateCount, boolean late, String unbilledReason, Long periodId)`; `unbilledReason` is null, `no_subscription` or `meter_not_priced`; `late` = the period containing `occurredAt` is INVOICED and `receivedAt > finalizedAt`.
  - `GET /v1/explorer/events?customerId=&eventId=&limit=` (limit 1..500, default 100).

- [ ] **Step 1: Write the failing tests**
  - `IngestionServiceTest.duplicatesAreCounted`: same event 3 times -> `ACCEPTED, DUPLICATE, DUPLICATE`, stored `duplicate_count` 2; a `CONFLICT` leaves it unchanged.
  - `ConcurrentIngestionTest`: still 500 rows; `sum(duplicate_count)` = 3,500 (8 x 500 - 500).
  - `EventExplorerTest`: on-time January event -> `late=false, unbilledReason=null, periodId=<jan>`; event received after January's invoice -> `late=true`; event on `storage_gb` (not priced) -> `meter_not_priced`; event before the subscription started -> `no_subscription, periodId=null`; prefix `a-` finds only `a-*` ids; viewer allowed.
  - `Events.test.tsx`: search by customer and event id; badges "Duplicate x2", "Late", "Unbilled: meter not priced".
- [ ] **Step 2: Run** -> FAIL. **Step 3: Implement.** **Step 4: Run** `mvn -B -ntp verify`, `npm test` -> PASS.
- [ ] **Step 5: Commit** `feat(reconciliation): event explorer with duplicate, late and unbilled flags` (+ `docs/ingestion.md` duplicate counter, `docs/dashboard.md`, `docs/api.md`, ERD, changelog row 16) -> PR.

---

### Task 17: Simulator

**Files:**
- Create: `simulator/package.json`, `simulator/src/{random,usage,scenario,api,cli}.ts`, `simulator/test/{usage,scenario}.test.ts`
- Modify: `.github/workflows/ci.yml` (job `simulator`: `npm ci && npm test`), `Makefile` (`simulate`), `CLAUDE.md`
- Docs: `docs/simulator.md`

**Interfaces:**
- Consumes: REST only - `POST/GET /v1/customers`, `POST /v1/customers/{id}/subscriptions`, `POST /v1/subscriptions/{id}/plan-changes`, `POST /v1/plans` + versions, `POST /v1/meters`, `POST /v1/events` (X-Api-Key), `GET /v1/invoices`.
- Produces: `rng(seed: number): () => number` (mulberry32); `hourlyWeight(hourUtc: number): number`; `generateEvents(o: { customerRef: string; meter: string; from: Date; to: Date; perDay: number; seed: number; burstDays?: number[] }): EventInput[]` with ids `${customerRef}-${meter}-${n}`; `buildScenario(o: { customers: number; days: number; seed: number; now: Date }): Scenario` (plans `pro` and `basic` from Plan 1's fixtures + `team` with MAX `seats`; customer refs `sim-<seed>-<n>`; 10% change plan inside the open period; 2% of batches resent as duplicates; 1% late events dated in the first period); CLI `node src/cli.ts --base-url --admin-user --admin-password --api-key --customers 50 --days 45 --seed 42`.
- Order the CLI follows, so the scheduler never closes a period before its usage arrives: create meters/plans (409 = exists, reuse) -> customers (409 = reuse) -> all history events -> subscriptions starting `days` ago -> plan changes inside the open period -> resend duplicate batches -> wait (poll `GET /v1/invoices`, max 3 min) until first periods are invoiced -> send late events -> with `--settle`: `POST /v1/periods/rerate-due`, `POST /v1/reconciliation/run` -> print a summary (customers, events sent, accepted / duplicate / rejected, invoices, adjustments, mismatches). Exit code 1 if `--settle` finds a `MISMATCH`.

- [ ] **Step 1: Write the failing tests**: `sameSeedSameEventIds` (two runs, same seed -> identical arrays); `busiestHourAtLeastThreeTimesQuietest` (`hourlyWeight` over 24 h); `burstDaysHaveAtLeastThreeTimesTheEvents`; `idsUniquePerCustomer`; `quantitiesArePositiveIntegers`; `duplicatesAreExactCopiesOfEarlierEvents`; `lateEventsFallInTheFirstPeriod`; `planChangesFallInsideTheOpenPeriod`.
- [ ] **Step 2: Run** `cd simulator && npm test` -> FAIL. **Step 3: Implement.** **Step 4: Run** -> PASS.
- [ ] **Step 5: Live check** against `docker compose up --build -d`: run with `--customers 50 --days 45 --seed 42`, with `--settle` (spec section 8 end-to-end: simulator -> close -> late events -> rerate -> reconciliation, expected 0 mismatches); then run it again with the same seed (all events `DUPLICATE`, no new customers). Record the real summary output in `docs/simulator.md`.
- [ ] **Step 6: Commit** `feat(simulator): seeded usage simulator` (+ docs, changelog row 17) -> PR.

---

### Task 18: Benchmarks

**Files:**
- Create: `bench/k6/{ingest-batch,ingest-single,close}.js`, `bench/seed-close.ts` (customers + subscriptions via REST, reuses `simulator/src/api.ts`), `bench/seed-close.sql` (1M events via `generate_series`, payload hash with `sha256()`), `bench/run.sh`, `docs/benchmarks.md`
- Modify: `Makefile` (`bench`)

**Interfaces:**
- Consumes: Task 12 `POST /v1/periods/close-due` -> `JobRun(count, millis)`; Task 17 `simulator/src/api.ts`.
- Produces: k6 scenarios: `ingest-batch` (8 VUs, 60 s, 1,000 unique events per request, reports events/s = requests/s x 1,000, p95/p99); `ingest-single` (32 VUs, 60 s, `POST /v1/events/one`); `close` (one request to `close-due` after seeding 1,000 customers and 1,000,000 events dated in their due period; reports `millis` and the k6 request duration).

- [ ] **Step 1: Implement** the k6 scripts, the seeding and `bench/run.sh` (compose up, seed, k6 runs, writes `bench/results/<date>-<host>.json`; k6 from its GitHub release).
- [ ] **Step 2: Dry run** each k6 script at 1 VU for 5 s against a compose stack: no failed requests, the summary prints events/s and p95/p99.
- [ ] **Step 3: Measure** in the cloud dev container; record hardware (`nproc`, memory, Docker version, PostgreSQL settings) and the numbers. Sami runs `make bench` on the Mac (hardware: model, CPU, RAM) and sends the JSON.
- [ ] **Step 4: Judge** against the targets. A miss is published with the measured bottleneck (`EXPLAIN ANALYZE` of the totals query, close time per period) and the proposed fix (e.g. an hourly rollup table); the fix is a separate task only if Sami wants it.
- [ ] **Step 5: Commit** `perf(bench): k6 ingestion and period-close benchmarks` (+ `docs/benchmarks.md` (method, hardware, results, verdict), changelog row 18) -> PR.

---

### Task 19: Deploy to Railway and publish the docs site

**Files:**
- Create: `src/main/resources/application-prod.yml`, `.github/workflows/deploy.yml`, `.github/workflows/docs.yml`, `docs/deploy.md`
- Modify: `application.yml` (`server.port: ${PORT:8080}`), `web/BillingUsers.java` or config (password hashes from `ADMIN_PASSWORD_HASH`, `VIEWER_PASSWORD_HASH` in prod), `ingestion/internal/IngestionProperties.java` (prod refuses the dev key)
- Test: `ProdProfileTest.java`

**Interfaces:**
- Produces: profile `prod` that fails to start without `DB_URL`, `DB_USER`, `DB_PASSWORD`, `ADMIN_PASSWORD_HASH`, `VIEWER_PASSWORD_HASH`, `INGESTION_API_KEY`, or with `INGESTION_API_KEY=dev-ingestion-key`; `deploy.yml` runs on `workflow_run` of CI on `main` when CI succeeded: `railway up --service app --detach` with secret `RAILWAY_TOKEN`, then polls `${{ vars.APP_URL }}/actuator/health` until `UP` (5 min max); `docs.yml` builds MkDocs and publishes to GitHub Pages on push to `main`.

- [ ] **Step 1: Write the failing tests** `ProdProfileTest`: prod profile with all variables -> context starts; missing `ADMIN_PASSWORD_HASH` -> startup fails naming the variable; `INGESTION_API_KEY=dev-ingestion-key` -> startup fails.
- [ ] **Step 2: Run** -> FAIL. **Step 3: Implement** config, workflows, `docs/deploy.md` (Railway project with PostgreSQL plugin; variables, incl. `DB_URL=jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}`; how to make BCrypt hashes; costs).
- [ ] **Step 4: Sami's steps (on his account)**: Railway project + PostgreSQL + service `app` + variables; repo secret `RAILWAY_TOKEN`, repo variable `APP_URL`; GitHub Pages source = GitHub Actions. Then merge.
- [ ] **Step 5: Verify live**: health `UP`; viewer login on the live URL; simulator against it (`--customers 20 --days 45`); a short k6 `ingest-batch` run against Railway, added to `docs/benchmarks.md` as "Railway (plan, region)"; docs site URL returns 200.
- [ ] **Step 6: Commit** `ci(deploy): Railway deploy and docs site` (+ docs, changelog row 19) -> PR. Live numbers go in a follow-up `docs:` commit after Step 5.

---

### Task 20: End-to-end smoke, demo and case-study README

**Files:**
- Create: `frontend/e2e/{smoke,screenshots}.spec.ts`, `frontend/playwright.config.ts`, `docs/demo.md`, `docs/img/*.png`
- Modify: `.github/workflows/ci.yml` (job `e2e`: compose up, simulator `--customers 10 --days 45 --settle`, Playwright smoke), `README.md`, `docs/index.md`

**Interfaces:**
- Consumes: everything above; the live URL from Task 19.

- [ ] **Step 1: Write the smoke** `smoke.spec.ts` (against the compose stack seeded by the simulator): wrong password -> inline error, no browser dialog; viewer login -> customers list has 10 rows; a customer page shows the upcoming invoice total; invoices list has `INVOICE` rows; reconciliation shows "0 mismatches"; viewer sees no "Re-rate period"; deep link reload works.
- [ ] **Step 2: Run** `npx playwright test` locally -> PASS (it fails until the stack is seeded - that is the check).
- [ ] **Step 3: Screenshots** `screenshots.spec.ts` at `deviceScaleFactor: 2` -> `docs/img/{customer,invoice,plan,reconciliation,events}.png`, from simulator data.
- [ ] **Step 4: Demo script** `docs/demo.md`: a 3-minute walk-through (the story: usage in -> invoice -> late event -> adjustment -> reconciliation zero). Sami records the video and sends the link.
- [ ] **Step 5: README as a case study**: the problem, the approach (and why not microservices), the hard parts with the proof for each (test names, ADRs), measured benchmarks with hardware, screenshots, live demo URL + viewer credentials, docs site, out of scope (spec section 2), how to run. Every number from Tasks 17-19 runs.
- [ ] **Step 6: Commit** `docs: case-study README, demo script and end-to-end smoke` (+ changelog row 20) -> PR. Video link added in a follow-up commit once Sami has it.
