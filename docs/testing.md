# Testing

Backend numbers on this page come from one run of `mvn -B -ntp verify` on 2026-12-15 (Task 15, the last
backend change, before the PR): **152 tests, 0 failures, 0 skipped**, about 2 minutes including Docker
start-up. The dashboard has its own suite: `npm test` in `frontend/` (Vitest + Testing Library, jsdom),
**108 tests, 0 failures** on 2026-12-15 (Task 15, before the PR).

## How

- **Real PostgreSQL 16** through Testcontainers (`@ServiceConnection`) - never H2. Tests that need exact
  document numbers (`INV-000001`) get their own application context and so their own database.
- **Controlled time**: a `MutableClock` replaces the `Clock` bean; tests set and advance it. No sleeps.
- **Usage goes in through `IngestionPort`**, never through SQL, so idempotency and validation are exercised.
- **Property tests** (jqwik, 1,000 tries each) for the rating engine's invariants.
- **Concurrency tests** release threads together with a latch: 8 threads x 500 identical events -> 500
  rows; 20 periods finalized from 4 threads -> `INV-000001..INV-000020`; one period finalized twice at once ->
  one invoice.
- **Mutation checks** by hand for each task: break a rule (rounding, a boundary, a lock, a grace check...),
  confirm the right test fails, restore. Listed in each pull request.
- **Module boundaries**: `ModularityTest` runs `ApplicationModules.verify()`.

## Test classes

| Area | Class | Tests |
|---|---|---|
| App | `ApplicationSmokeTest` (health, auth, roles, OpenAPI) | 6 |
| App | `ModularityTest` | 1 |
| Web | `MeControllerTest` (roles, no Basic challenge for the dashboard), `SpaHostingTest` (deep links) | 2 + 1 |
| App | `EndToEndBillingTest` (3 customers, 2 months, duplicates, late events, plan change, cancel) | 1 |
| Shared | `MoneyTest`, `HashingTest`, `GlobalExceptionHandlerTest` | 7 + 1 + 3 |
| Catalog | `PlanValidatorTest`, `CatalogApiTest`, `CatalogControllerTest` | 14 + 8 + 9 |
| Customers | `BillingCalendarTest`, `SubscriptionServiceTest`, `CustomersControllerTest` | 6 + 12 + 2 |
| Ingestion | `IngestionServiceTest`, `ConcurrentIngestionTest`, `EventsControllerTest` | 8 + 1 + 5 |
| Usage | `UsageApiTest`, `UsageControllerTest` | 9 + 1 |
| Rating | `RatingEngineTest`, `RatingPropertiesTest` (5 properties x 1,000 tries) | 18 + 5 |
| Invoicing | `FinalizerTest`, `UpcomingInvoiceTest`, `ConcurrentFinalizeTest`, `RerateTest`, `SchedulingTest`, `RerateJobTest`, `InvoiceListTest` (lists, job triggers) | 10 + 4 + 2 + 3 + 1 + 1 + 4 |
| Reconciliation | `ReconciliationTest`, `ReconciliationJobTest` | 6 + 1 |
| **Total** | | **152** |

## Coverage (JaCoCo, lines)

| Module | Lines covered |
|---|---|
| `shared` | 94.7% (36 / 38) |
| `catalog` | 91.6% (206 / 225) |
| `customers` | 98.1% (154 / 157) |
| `ingestion` | 98.2% (109 / 111) |
| `usage` | 98.1% (53 / 54) |
| `rating` | 97.6% (83 / 85) |
| `invoicing` | 100.0% (364 / 364) |
| `reconciliation` | 98.2% (110 / 112) |
| `web` | 100.0% (43 / 43) |
| **Total** | **97.2% (1,159 / 1,192)** |

## Dashboard tests (Vitest)

| File | What | Tests |
|---|---|---|
| `src/api/client.test.ts` | Basic + XHR headers, API error -> `ApiError`, non-JSON -> `unknown`, 204 | 4 |
| `src/auth/AuthContext.test.tsx` | login via `/v1/me`, wrong password, logout, viewer role, refresh | 5 |
| `src/App.test.tsx` | redirect to login and back, inline wrong password, deep link, sign out, `AdminOnly` | 6 |
| `src/lib/money.test.ts` | `formatCents` / `formatMicros` / `formatSignedCents` / `sumCents`: credits, sub-cent prices, thousands, exactness limit; `parseDollarsToMicros`: sub-cent prices, grouping, 6-decimal limit, bad input, round trip with `formatMicros` | 40 |
| `src/lib/format.test.ts` | `parseQuantity`: grouping, fractions and negatives refused, exactness limit | 11 |
| `src/components/PriceEditor.test.tsx` | a tiered price submits exact micros and no extra keys; flat / per-unit / package; a tier gap and a bad price shown before submit; one price per meter, missing date; a correction starts from the version's prices; the server's `invalid_plan` message | 7 |
| `src/pages/Customers.test.tsx` | one row per customer, filter by ref or name, link, API failure | 4 |
| `src/pages/Customer.test.tsx` | segments with version labels, usage per meter, upcoming invoice lines and total, periods, no open period, unknown customer | 6 |
| `src/pages/Invoices.test.tsx` | number, type, customer, period, signed totals; type filter; admin close job reloads; no buttons for viewers | 4 |
| `src/pages/Invoice.test.tsx` | lines, the period's documents with signed amounts and total, re-rate 201 opens the adjustment, 204 says nothing changed, viewer has no button, adjustment links its invoice, unknown number | 7 |
| `src/pages/Reconciliation.test.tsx` | usage / billed / diff and badge, summary, status filter, "0 mismatches", admin run, 403 -> "Admins only", viewer has no button | 6 |
| `src/pages/Plan.test.tsx` | plans list; versions newest first with date, lock and the correction chain; prices and tiers in dollars; segments with customer links; no buttons for viewers; admin correction and new version send the right body; no new version while the list reloads | 8 |
| **Total** | | **108** |

The report is at `target/site/jacoco/index.html` after `mvn verify` (`make test`).
