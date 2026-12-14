# Billing Core (backend) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A tested Spring Boot backend that ingests usage events idempotently, rates them against versioned plans, finalizes gapless invoices, issues adjustments for late events and price corrections, and reconciles usage against what was billed.

**Architecture:** One Spring Boot app split into Spring Modulith modules (`shared`, `catalog`, `customers`, `ingestion`, `usage`, `rating`, `invoicing`, `reconciliation`, `web`) under `io.github.samiba10.billing`, verified by `ApplicationModules.verify()`. PostgreSQL 16 with Flyway; cross-module reactions use Spring application events (`@ApplicationModuleListener`). Rating is a pure function with no I/O.

**Tech Stack:** Java 21, Spring Boot 4.0.9, Spring Modulith 2.0.x (BOM), Spring Data JPA + `JdbcClient` for aggregation SQL, Flyway, PostgreSQL 16, Spring Security, springdoc-openapi 3.0.0, JUnit 5, Testcontainers (version from Boot's dependency management, `@ServiceConnection`), jqwik 1.9.x, JaCoCo 0.8.12, Docker Compose, GitHub Actions, MkDocs Material.

**Spec:** `docs/superpowers/specs/2026-12-09-usage-billing-engine-design.md`

**Out of this plan (Plan 2: `docs/superpowers/plans/2026-12-14-dashboard-simulator-deploy.md`):** React dashboard, simulator, k6 benchmarks, Railway deploy, demo video, case-study README.

## Global Constraints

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

## Review Focus

1. **Negative quantity** in an event -> rejected per item (`REJECTED`, reason `negative_quantity`); zero is accepted. Pinned in Task 5.
2. **Event at an exact boundary** (`occurred_at == period end` or `== plan change instant`) -> counted in the *next* period/segment, never both, never neither. Pinned in Task 6.
3. **Plan change effective before the current open period start** (would rewrite an invoiced period) -> 422 `change_in_closed_period`. Pinned in Task 4.
4. **Overflow** (huge quantity x price) -> `ArithmeticException` surfaces as 422 `amount_overflow`, not 500 and not a wrapped number. Pinned in Task 7 (engine) and Task 8 (API).
5. **The same event id twice inside one batch** -> first `ACCEPTED`, second `DUPLICATE` (same payload) or `CONFLICT` (different payload); counted once. Pinned in Task 5.

---

## File structure

Base: `src/main/java/io/github/samiba10/billing/`, tests mirror under `src/test/java/...`. Each module's public API is its top-level package; internals go in `internal`.

```
BillingApplication.java
shared/        Money.java, Hashing.java, ApiError.java, GlobalExceptionHandler.java, ClockConfig.java
catalog/       CatalogApi.java, MeterView, PlanVersionView, PriceView, TierView (records), PriceType, Aggregation
catalog/internal/  entities, repositories, CatalogService, CatalogController, PlanValidator
customers/     CustomersApi.java, SubscriptionView, SegmentView, BillingCalendar.java, events: SubscriptionStarted, PlanChanged, SubscriptionCancelled
customers/internal/ entities, repositories, SubscriptionService, CustomersController
ingestion/     IngestionPort.java, EventInput, IngestResult, IngestStatus
ingestion/internal/ UsageEventRepository (JdbcClient), IngestionService, EventsController, ApiKeyFilter
usage/         UsageApi.java, UsageTotals
usage/internal/ UsageQueries (JdbcClient)
rating/        RatingEngine.java, RatingInput, SegmentInput, RatedLine, InputsHash
invoicing/     InvoicingApi.java, InvoiceView, InvoiceLineView, DocumentType, PeriodState
invoicing/internal/ entities, PeriodOpener (listener), PeriodCloser, Finalizer, DocumentNumbers, RerateService, InvoicesController, Scheduling
reconciliation/ ReconciliationApi.java, ReconciliationRow, ReconStatus
reconciliation/internal/ ReconciliationService, ReconciliationController
web/           SecurityConfig.java, OpenApiConfig.java
src/main/resources/ application.yml, db/migration/V1..V6
```

---

### Task 0: Repo guidance - CLAUDE.md and skills

Lands first, so every later task (and every Claude Code session) works from it. Docs-only PR; the
"test" is that a fresh session reading only these files can answer the checks in Step 1.

**Files:**
- Create: `CLAUDE.md`, `.claude/skills/verify/SKILL.md`, `.claude/skills/ship-pr/SKILL.md`, `.claude/skills/docs-sync/SKILL.md`, `.claude/skills/money-review/SKILL.md`, `.claude/skills/billing-scenario-test/SKILL.md`, `.claude/skills/new-migration/SKILL.md`, `docs/changelog.md` (row 0)

**`CLAUDE.md` must contain** (short, like grand-hotel-booking's):
- What and why (2 lines, link to the spec and this plan); owner Sami; built from Dec 2026, dates truthful, no backdating or history rewriting.
- Working with Sami: explain plans and steps in **Hebrew**; code, comments, commits, PRs, docs in **English**; one step per PR; say the next step.
- Stack (from this plan's header) and the module table (package -> owns -> may call), stating that cross-module calls go only through each module's top-level API package and reactions through application events; `ModularityTest` enforces it.
- Commands: `mvn -B -ntp verify`, single test `mvn -B -ntp -Dtest=<Class> test`, `docker compose up --build -d`, `make docs` (or `mkdocs serve`). Note: tests need Docker running (Testcontainers).
- Rules that must not break - copy the **Global Constraints** list of this plan verbatim.
- Workflow: branch from `main`, conventional commits with module as scope, CI green, squash merge; skills list with one line each.

**Skills** (each a `SKILL.md` with `name` + `description` frontmatter):

| Skill | Description (frontmatter) | Body must cover |
|---|---|---|
| `verify` | Run the checks CI runs before saying a change is done; report real numbers. | table: changed area -> command (`mvn -B -ntp verify`; single module test; `docker compose build`; `mkdocs build --strict`); Docker must be up for Testcontainers; report test counts + JaCoCo % from output; name any check that could not run. |
| `ship-pr` | Take a verified change from branch to PR on samiba10/usage-billing-engine. | branch naming `<type>/<topic>`; verify -> docs-sync -> commit (`<type>(<module>): ...`) -> push -> `gh pr create` (REST `gh api repos/samiba10/usage-billing-engine/pulls` fallback) with body: what/why, how verified, docs touched; explain to Sami in Hebrew; never merge unless asked. |
| `docs-sync` | Decide which docs, diagrams and numbers a change must update, in the same commit. | table: change -> doc (`changelog.md` always; `decisions.md` ADR for any trade-off; `architecture.md` module map/ERD; per-feature pages `money.md`, `catalog.md`, `billing-periods.md`, `ingestion.md`, `usage.md`, `rating.md`, `invoicing.md`, `rerating.md`, `reconciliation.md`, `api.md`, `testing.md`); Mermaid only; numbers only from a real run; `mkdocs.yml` nav for new pages. |
| `money-review` | Review any change that touches amounts, prices, quantities or rounding before it is committed. | checklist: no `float`/`double`/`BigDecimal` in money paths (grep command); units named in variable names (`...Minor`, `...Micros`); `Math.multiplyExact`/`addExact`; round once per line via `Money.microsToMinor`; overflow -> `ArithmeticException` -> 422; worked-example test with exact cents added to `RatingEngineTest` or the feature test; finalized documents never updated (grep for `UPDATE documents`). |
| `billing-scenario-test` | Write an integration test for a billing flow (subscribe, ingest, close, rerate, reconcile) with controlled time. | `@SpringBootTest` + `@Import(PostgresTestConfig)`; `MutableClock` bean (advance with `clock.advance(Duration)`); fixture builders for the `pro`/`basic` plans used in Tasks 3/7/8; ingest through `IngestionPort`, not SQL; each test uses its own customer refs; assert exact cents and document numbers; concurrency pattern (`ExecutorService` + `CountDownLatch` start gate). |
| `new-migration` | Add a database change safely. | Flyway append-only: next `V<n>__<snake_desc>.sql`, never edit a merged migration; money/quantity columns `bigint`, timestamps `timestamptz`; add indexes the queries need and say which query; run `mvn -B -ntp verify` (Testcontainers applies all migrations from scratch); update ERD in `docs/architecture.md`. |

- [ ] **Step 1: Write the files.** Check by reading only `CLAUDE.md` + skills: (a) which unit is a unit price stored in? (micros) (b) what command proves a change? (c) where does a new ADR go? (d) may `invoicing` call an `ingestion.internal` class? (no) - every answer is in the files.
- [ ] **Step 2: Commit** directly as the second commit on `main` (repo has no CI yet): `chore: CLAUDE.md and repo skills` and push. Later tasks go through PRs.

---

### Task 1: Project skeleton, security baseline, CI

**Files:**
- Create: `pom.xml`, `BillingApplication.java`, `shared/ClockConfig.java`, `shared/ApiError.java`, `shared/GlobalExceptionHandler.java`, `web/SecurityConfig.java`, `web/OpenApiConfig.java`, `src/main/resources/application.yml`, `src/main/resources/db/migration/V1__baseline.sql` (empty comment), `docker-compose.yml` (postgres:16 + app), `Dockerfile`, `Makefile` (`test`, `up`, `down`, `docs`), `.github/workflows/ci.yml`, `.gitignore`, `README.md` (short: what, run, status "in progress since Dec 2026"), `mkdocs.yml`, `docs/index.md`, `docs/decisions.md` (ADR-1 modular monolith, ADR-2 integer money + micro unit prices, ADR-3 real Postgres in tests), `docs/architecture.md` (Mermaid module map from spec section 6); Modify `docs/changelog.md`, `CLAUDE.md` (only if a command changed)
- Test: `ModularityTest.java`, `ApplicationSmokeTest.java`, `support/PostgresTestConfig.java`

**Interfaces:**
- Produces: `Clock` bean; `ApiError(String code, String message, Instant timestamp)`; `GlobalExceptionHandler` maps `ArithmeticException` -> 422 `amount_overflow`, `jakarta.validation` errors -> 400 `validation_failed`, `DomainException(String code, int status)` -> that status. `DomainException` lives in `shared`.
- Security: `/v1/events/**` -> API key (filter added in Task 5; permit here); `GET /v1/**` -> role `VIEWER` or `ADMIN`; other `/v1/**` -> `ADMIN`; HTTP Basic; users from `billing.users` config (`admin`/`viewer`, BCrypt hashes, dev passwords documented in README). `/actuator/health`, `/v3/api-docs/**`, `/swagger-ui/**` public.
- `PostgresTestConfig`: `@TestConfiguration` with `@Bean @ServiceConnection PostgreSQLContainer<?>("postgres:16-alpine")`; all integration tests `@Import` it.

- [ ] **Step 1: Write `ModularityTest`** - `ApplicationModules.of(BillingApplication.class).verify()`; and `ApplicationSmokeTest` - context loads, `GET /actuator/health` = 200, `GET /v1/anything` without auth = 401.
- [ ] **Step 2: Run** `mvn -B -ntp verify` -> FAIL (no app).
- [ ] **Step 3: Implement** the files above. CI: `actions/setup-java` temurin 21, `mvn -B -ntp verify`, upload `target/site/jacoco`, then `docker compose build`.
- [ ] **Step 4: Run** `mvn -B -ntp verify` -> PASS; `docker compose up --build -d && curl -sf localhost:8080/actuator/health` -> `{"status":"UP"}`.
- [ ] **Step 5: Commit** `chore: project skeleton, security baseline, CI, docs site` -> PR.

---

### Task 2: Money arithmetic

**Files:** Create `shared/Money.java`; Test `shared/MoneyTest.java`

**Interfaces:**
- Produces: `Money.MICROS_PER_MINOR = 10_000L`; `static long microsToMinor(long micros)` (half away from zero); `static long divRoundHalfAway(long numerator, long denominator)` (denominator > 0); `static long mul(long a, long b)` (= `Math.multiplyExact`).

- [ ] **Step 1: Write tests**
```java
@Test void roundsHalfAwayFromZero() {
  assertEquals(1, Money.microsToMinor(5_000));
  assertEquals(0, Money.microsToMinor(4_999));
  assertEquals(-1, Money.microsToMinor(-5_000));
  assertEquals(2, Money.microsToMinor(15_000));
  assertEquals(1150, Money.microsToMinor(11_500_000));
}
@Test void divRounds() { assertEquals(1633, Money.divRoundHalfAway(4900L * 10, 30)); assertEquals(1634, Money.divRoundHalfAway(4901L * 10, 30)); }
@Test void overflowThrows() { assertThrows(ArithmeticException.class, () -> Money.mul(Long.MAX_VALUE, 2)); }
```
- [ ] **Step 2: Run** `mvn -B -ntp -Dtest=MoneyTest test` -> FAIL.
- [ ] **Step 3: Implement** with `Math.floorDiv`-free logic: sign-aware `(abs(n) + d/2) / d` using exact ops.
- [ ] **Step 4: Run** -> PASS.
- [ ] **Step 5: Commit** `feat(shared): integer money arithmetic` (+ docs `docs/money.md`: units, rounding rule, examples above) -> PR.

---

### Task 3: Catalog - meters, plans, versions, prices, corrections

**Files:** Create `catalog/*`, `catalog/internal/*`, `db/migration/V2__catalog.sql`; Test `catalog/CatalogApiTest.java`, `catalog/internal/PlanValidatorTest.java`, `catalog/internal/CatalogControllerTest.java`

**Interfaces:**
- Produces (records): `MeterView(String code, String unit, Aggregation aggregation)`; `enum Aggregation { SUM, MAX }`; `enum PriceType { FLAT, PER_UNIT, TIERED, VOLUME, PACKAGE }`; `TierView(long fromQty, Long toQty /*null = unbounded*/, long unitPriceMicros, long flatFeeMicros)`; `PriceView(long id, PriceType type, String meterCode /*null for FLAT*/, long amountMicros /*FLAT fee per full period, PER_UNIT price, PACKAGE block price*/, long packageSize, List<TierView> tiers)`; `PlanVersionView(long id, String planCode, int version, Instant effectiveFrom, boolean locked, Long correctedById, List<PriceView> prices)`.
- `CatalogApi`: `MeterView meter(String code)`, `Optional<MeterView> findMeter(String code)`, `PlanVersionView version(long id)`, `PlanVersionView effectiveForBilling(long versionId)` (follows `correctedById` chain to the last), `void lock(long versionId)`, `PlanVersionView latest(String planCode)`.
- REST: `POST /v1/meters`, `GET /v1/meters`, `POST /v1/plans`, `POST /v1/plans/{code}/versions`, `GET /v1/plans/{code}/versions`, `POST /v1/plans/{code}/versions/{n}/corrections` (creates version n' with `corrects = n`, sets n.`correctedById`; allowed only on locked versions - that is the point).
- Validation (`PlanValidator`): tiers sorted, first `fromQty == 0`, contiguous (`to == next.from`), only last unbounded; `PACKAGE` needs `packageSize > 0`; usage prices need an existing meter; at most one price per meter per version; all amounts `>= 0`. Failure -> 400 `invalid_plan` with the rule in `message`.
- Locked version: any edit -> 409 `version_locked` (versions are only created, never updated; the test asserts no update endpoint mutates a locked one).

- [ ] **Step 1: Write tests** - validator cases (gap `[0,1000)[1500,∞)` -> invalid; two unbounded -> invalid; valid 3-tier passes); API: create meter `api_calls` SUM, plan `pro` v1 with FLAT 49,000,000 micros + TIERED api_calls tiers `[0,1000)@0, [1000,10000)@1000, [10000,∞)@500`; `lock(v1)`; correction of v1 returns v2 and `effectiveForBilling(v1).version() == 2`; correction of unlocked version -> 409 `version_not_locked`; viewer POST -> 403.
- [ ] **Step 2: Run** -> FAIL.
- [ ] **Step 3: Implement** entities + `V2__catalog.sql` (`meters`, `plans`, `plan_versions(corrected_by_id fk)`, `prices`, `price_tiers`).
- [ ] **Step 4: Run** `mvn -B -ntp verify` -> PASS (incl. ModularityTest).
- [ ] **Step 5: Commit** `feat(catalog): meters, versioned plans, price corrections` (+ `docs/catalog.md`, ERD in `docs/architecture.md`, ADR-4 "price change = new version; correction = linked version") -> PR.

---

### Task 4: Customers, subscriptions, segments, billing calendar

**Files:** Create `customers/*`, `customers/internal/*`, `db/migration/V3__customers.sql`; Test `customers/BillingCalendarTest.java`, `customers/SubscriptionServiceTest.java`

**Interfaces:**
- Consumes: `CatalogApi.latest`, `CatalogApi.lock`, `CatalogApi.version`.
- Produces: `record Period(Instant from, Instant to)`; `BillingCalendar.periodStarting(Instant start, int anchorDay) -> Period` (next period begins at `to`). Anchor day = subscription start's day of month (UTC); boundaries keep the start's time of day; the day clamps to the month's last day when the anchor is beyond it.
- `SegmentView(long id, long subscriptionId, long planVersionId, Instant from, Instant to /*null = open*/)`; `SubscriptionView(long id, long customerId, int anchorDay, Instant startedAt, Instant cancelledAt, List<SegmentView> segments)`.
- `CustomersApi`: `SubscriptionView subscription(long id)`, `List<SegmentView> segmentsOverlapping(long subscriptionId, Instant from, Instant to)`, `Optional<Long> customerIdByExternalRef(String ref)`, `boolean customerExists(long id)`, `Optional<SegmentView> activeSegmentAt(long customerId, Instant at)`.
- Events (records, published in the same transaction): `SubscriptionStarted(long subscriptionId, long customerId, Instant startedAt, int anchorDay)`, `PlanChanged(long subscriptionId, long oldSegmentId, long newSegmentId, Instant at)`, `SubscriptionCancelled(long subscriptionId, Instant at)`.
- REST: `POST /v1/customers {externalRef, name}`, `GET /v1/customers`, `GET /v1/customers/{id}`, `POST /v1/customers/{id}/subscriptions {planCode, startAt}`, `POST /v1/subscriptions/{id}/plan-changes {planCode, effectiveAt}`, `POST /v1/subscriptions/{id}/cancel {at}`.
- Rule: one active subscription per customer (409 `subscription_exists`). Plan change `effectiveAt` must be `>=` the start of the subscription's current OPEN period - the service asks via a `customers`-owned port `OpenPeriodLookup` (interface in `customers`, implemented in `invoicing`) to avoid a module cycle; violation -> 422 `change_in_closed_period`. Subscribing locks the plan version.

- [ ] **Step 1: Write tests**
```java
// BillingCalendarTest
assertEquals(new Period(at("2027-01-31T10:00:00Z"), at("2027-02-28T10:00:00Z")), BillingCalendar.periodStarting(at("2027-01-31T10:00:00Z"), 31));
assertEquals(at("2027-03-31T10:00:00Z"), BillingCalendar.periodStarting(at("2027-02-28T10:00:00Z"), 31).to());
assertEquals(at("2028-02-29T10:00:00Z"), BillingCalendar.periodStarting(at("2028-01-31T10:00:00Z"), 31).to());
assertEquals(at("2027-02-15T00:00:00Z"), BillingCalendar.periodStarting(at("2027-01-15T00:00:00Z"), 15).to());
```
  Service: subscribe -> one open segment, version locked, `SubscriptionStarted` published (use Modulith `Scenario` / `PublishedEvents`); change plan at T -> old segment `to == T`, new segment `from == T`; change effective before open period start -> 422 `change_in_closed_period` (stub `OpenPeriodLookup`); cancel -> last segment closed, event published; second subscription -> 409.
- [ ] **Step 2: Run** -> FAIL.
- [ ] **Step 3: Implement**; `V3__customers.sql` (`customers(external_ref unique)`, `subscriptions`, `subscription_segments`, partial unique index one active subscription per customer).
- [ ] **Step 4: Run** `mvn -B -ntp verify` -> PASS.
- [ ] **Step 5: Commit** `feat(customers): subscriptions, segments, anniversary calendar` (+ `docs/billing-periods.md` with the clamping examples, ADR-5 anniversary billing in UTC) -> PR.

---

### Task 5: Ingestion - idempotent events, API key

**Files:** Create `ingestion/*`, `ingestion/internal/*`, `db/migration/V4__usage_events.sql`, `shared/Hashing.java`; Test `ingestion/IngestionServiceTest.java`, `ingestion/ConcurrentIngestionTest.java`, `ingestion/internal/EventsControllerTest.java`

**Interfaces:**
- Consumes: `CustomersApi.customerIdByExternalRef`, `CatalogApi.findMeter`, `Clock`.
- Produces: `record EventInput(String eventId, String customerRef, String meterCode, long quantity, Instant occurredAt)`; `enum IngestStatus { ACCEPTED, DUPLICATE, CONFLICT, REJECTED }`; `record IngestResult(String eventId, IngestStatus status, String reason)`; `interface IngestionPort { List<IngestResult> ingest(List<EventInput> events); }`.
- `Hashing.sha256Hex(String)`; payload hash = sha256 of `meterCode|quantity|occurredAt.toEpochMilli()`.
- Table `usage_events(id bigserial, customer_id, event_id varchar(128), meter_code, quantity bigint check >= 0, occurred_at, received_at, payload_hash char(64), unique(customer_id, event_id))`, index `(customer_id, meter_code, occurred_at)`.
- Insert: `INSERT ... ON CONFLICT (customer_id, event_id) DO NOTHING RETURNING id`; no row -> read stored hash -> DUPLICATE or CONFLICT. Each event its own statement inside one transaction per batch; results in input order.
- Reasons for REJECTED: `unknown_customer`, `unknown_meter`, `negative_quantity`, `future_event` (`occurredAt > now + 5m`), `blank_event_id`.
- REST: `POST /v1/events` body `{events:[...]}` (1..1000, else 400 `batch_size`) -> 200 `{results:[...]}`; single-event convenience `POST /v1/events/one` -> 202 ACCEPTED/DUPLICATE, 409 CONFLICT, 422 REJECTED. `ApiKeyFilter`: header `X-Api-Key` == `billing.ingestion.api-key` else 401.
- "late" and "unbilled" are **derived** at read time (invoicing / reconciliation), not stored - avoids a module cycle; ADR-6 records this.

- [ ] **Step 1: Write tests** - accepted once then DUPLICATE; same id different quantity -> CONFLICT; quantity -1 -> REJECTED `negative_quantity`; quantity 0 -> ACCEPTED; `occurredAt = now+5m` -> ACCEPTED, `now+5m+1ms` -> REJECTED `future_event` (fixed `Clock`); unknown meter -> REJECTED, rest of batch still processed; same id twice in one batch -> `[ACCEPTED, DUPLICATE]` and `count(*) == 1`; 1,001 events -> 400; missing API key -> 401. Concurrency: 8 threads x same 500 events -> table has exactly 500 rows, each thread's results are only ACCEPTED/DUPLICATE, total ACCEPTED across threads == 500.
- [ ] **Step 2: Run** -> FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `mvn -B -ntp verify` -> PASS.
- [ ] **Step 5: Commit** `feat(ingestion): idempotent usage ingestion with API key` (+ `docs/ingestion.md` with Mermaid sequence, `docs/api.md`) -> PR.

---

### Task 6: Usage totals

**Files:** Create `usage/UsageApi.java`, `usage/UsageTotals.java`, `usage/internal/UsageQueries.java`; Test `usage/UsageApiTest.java`

**Interfaces:**
- Consumes: `CatalogApi.meter` (aggregation per meter).
- Produces: `record UsageTotals(Map<String, Long> byMeter, long eventCount)`; `UsageApi.totals(long customerId, Instant from, Instant to) -> UsageTotals` (SUM or MAX per meter, `occurred_at >= from AND < to`); `UsageApi.receivedAfter(long customerId, Instant from, Instant to, Instant receivedAfter) -> long` (count, for late detection); `UsageApi.meterCodes(long customerId, Instant from, Instant to) -> Set<String>`.

- [ ] **Step 1: Write tests** - SUM of 3 events = 600; MAX meter `seats` events 3,7,5 -> 7; event at exactly `to` excluded and included in `[to, to+1d)`; event at `from` included; empty range -> empty map, count 0; `receivedAfter` counts only events with `received_at > t`.
- [ ] **Step 2: Run** -> FAIL. **Step 3: Implement** one `JdbcClient` query grouped by meter, aggregation chosen per meter. **Step 4: Run** -> PASS.
- [ ] **Step 5: Commit** `feat(usage): usage totals per period/segment` (+ `docs/usage.md`) -> PR.

---

### Task 7: Rating engine (pure)

**Files:** Create `rating/RatingEngine.java`, `rating/RatingInput.java`, `rating/SegmentInput.java`, `rating/RatedLine.java`, `rating/InputsHash.java`; Test `rating/RatingEngineTest.java`, `rating/RatingPropertiesTest.java` (jqwik)

**Interfaces:**
- Consumes: `PlanVersionView`, `PriceView`, `TierView`, `PriceType` (catalog records only - no beans), `Money`.
- Produces: `record SegmentInput(long segmentId, PlanVersionView plan, Instant from, Instant to, Map<String, Long> usage)`; `record RatingInput(Instant periodFrom, Instant periodTo, List<SegmentInput> segments)`; `record RatedLine(long segmentId, long priceId, PriceType type, String meterCode, long quantity, long amountMinor, String explanation)`; `RatingEngine.rate(RatingInput) -> List<RatedLine>` (static, deterministic order: segment from, then price id); `InputsHash.of(RatingInput) -> String` (sha256 of canonical string).
- Rules: PER_UNIT `q x price`; TIERED graduated (each tier's units at its price, plus each reached tier's flatFee); VOLUME (all units at the tier containing q, plus that tier's flatFee; q = 0 -> first tier); PACKAGE `ceil(q / size) x price`; FLAT `divRoundHalfAway(feeMinor x segSeconds, periodSeconds)` where `feeMinor = microsToMinor(amountMicros)`. Usage lines: micros exact, then `microsToMinor` once. A meter with usage but no price on the plan produces no line (reconciliation reports it). `explanation` lists tiers used, e.g. `"1000-9999 x 9000 @ 1000µ; 10000+ x 5000 @ 500µ"`.

- [ ] **Step 1: Write tests** (plan = Task 3 fixture)
```java
assertEquals(1150, line(TIERED, 15_000).amountMinor());   // 0 + 9,000,000 + 2,500,000 micros
assertEquals(750,  line(VOLUME, 15_000).amountMinor());   // 15,000 x 500
assertEquals(600,  line(PACKAGE /*size 1000 @ 2,000,000*/, 2_500).amountMinor());
assertEquals(1633, flat(49_000_000, days(10), days(30)).amountMinor());   // 4900 x 10/30
assertEquals(4900, flat(49_000_000, days(30), days(30)).amountMinor());
assertThrows(ArithmeticException.class, () -> rate(perUnit(Long.MAX_VALUE / 2), qty(3)));
// tiers restart: two segments of the same plan, 12,000 calls each -> each TIERED line = 9,000x1000µ + 2,000x500µ = 10,000,000µ = 1000 cents
// (not one 24,000-call line = 1600 cents)
assertEquals(List.of(1000L, 1000L), tieredAmounts(twoSegments(12_000, 12_000)));
```
  Properties (jqwik, 1,000 tries): tiered amount non-decreasing in q; single-tier TIERED == VOLUME == PER_UNIT for same price; FLAT over N contiguous segments covering the period sums to full fee within N-1 cents; `rate` twice on same input -> equal lists; `InputsHash` equal for equal inputs, different when any quantity changes.
- [ ] **Step 2: Run** -> FAIL. **Step 3: Implement.** **Step 4: Run** `mvn -B -ntp verify` -> PASS; JaCoCo `rating` >= 95% lines.
- [ ] **Step 5: Commit** `feat(rating): pure rating engine with property tests` (+ `docs/rating.md` worked examples = the test values, ADR-7 tiers restart per segment, ADR-8 flat fee in arrears) -> PR.

---

### Task 8: Periods, close, finalization, upcoming invoice

**Files:** Create `invoicing/*`, `invoicing/internal/{PeriodOpener,PeriodCloser,Finalizer,DocumentNumbers,InvoicesController,Scheduling,OpenPeriodLookupImpl}.java`, `db/migration/V5__invoicing.sql`; Test `invoicing/FinalizerTest.java`, `invoicing/ConcurrentFinalizeTest.java`, `invoicing/UpcomingInvoiceTest.java`

**Interfaces:**
- Consumes: `CustomersApi`, `UsageApi.totals`, `CatalogApi.effectiveForBilling` (initial invoice uses `version(id)`; rerate uses corrected), `RatingEngine`, `InputsHash`, events from Task 4.
- Produces: `enum PeriodState { OPEN, INVOICED }`; `enum DocumentType { INVOICE, ADJUSTMENT }`; `InvoiceView(long id, String number, DocumentType type, long periodId, long customerId, Instant periodFrom, Instant periodTo, long totalMinor, Instant finalizedAt, String inputsHash, List<InvoiceLineView> lines)`; `InvoiceLineView(long segmentId, long priceId, String meterCode, long quantity, long amountMinor, String explanation)`; `InvoicingApi`: `InvoiceView finalizePeriod(long periodId)`, `int closeDue(Instant now)`, `InvoiceView upcoming(long customerId)` (not persisted, number null), `List<InvoiceView> documentsForPeriod(long periodId)`, `List<Long> invoicedPeriodIds()`, `Optional<PeriodRef> openPeriod(long subscriptionId)`; `record PeriodRef(long id, long subscriptionId, long customerId, Instant from, Instant to, PeriodState state, Instant finalizedAt)`.
- `PeriodOpener` (`@ApplicationModuleListener` on `SubscriptionStarted`): creates first period via `BillingCalendar`. On cancel: open period `to` = min(to, cancelledAt).
- `Finalizer.finalizePeriod` in one transaction: `SELECT ... FOR UPDATE` on `billing_periods`; already INVOICED -> return existing INVOICE (idempotent); segments overlapping period (clipped to period); usage per segment; rate with `version(planVersionId)`; zero-line invoice still issued (flat fee may be 0); number from `document_sequence` (single row, `UPDATE ... SET next = next + 1 RETURNING next - 1`, format `INV-%06d`); store `rating_runs(period_id, document_id, inputs_hash, event_count, totals_json)`; period -> INVOICED with `finalized_at = clock.now`; open the next period unless the subscription is cancelled at or before `to`.
- `closeDue(now)`: periods OPEN with `to + grace <= now`, each finalized in its own transaction. `Scheduling`: `@Scheduled(fixedDelayString = "${billing.invoicing.close-interval:PT1M}")`.
- REST: `GET /v1/invoices?customerId=`, `GET /v1/invoices/{number}`, `GET /v1/customers/{id}/invoices/upcoming`, `POST /v1/periods/{id}/finalize` (ADMIN; 409 `grace_not_elapsed` if `to + grace > now`).

- [ ] **Step 1: Write tests** (fixed `Clock`, advance with a `MutableClock` test bean)
  - subscription pro v1 from `2027-01-01T00:00Z`, 15,000 api_calls in January -> after `2027-02-02T00:00Z` `closeDue` -> one INVOICE: FLAT 4900 + TIERED 1150 = total 6050, number `INV-000001`, next period `[2027-02-01, 2027-03-01)` OPEN.
  - before grace elapsed: `closeDue` -> 0; `POST finalize` -> 409 `grace_not_elapsed`.
  - mid-cycle change on `2027-01-11T00:00Z` to `basic` -> two segments, two FLAT lines prorated (10/31 and 21/31), tiered lines per segment.
  - event at exactly `2027-02-01T00:00Z` lands in February, not January.
  - `upcoming` mid-January equals what finalize later produces for the same events (same lines, number null).
  - overflow via API: plan with PER_UNIT `Long.MAX_VALUE/2` micros + 3 events -> upcoming returns 422 `amount_overflow`.
  - Concurrency: two threads `finalizePeriod(p)` -> one INVOICE row; 20 periods finalized from 4 threads -> numbers exactly `INV-000001..INV-000020`, no gaps, no repeats.
- [ ] **Step 2: Run** -> FAIL. **Step 3: Implement** + `V5__invoicing.sql` (`billing_periods(unique(subscription_id, period_from))`, `documents`, `document_lines`, `rating_runs`, `document_sequence`). **Step 4: Run** `mvn -B -ntp verify` -> PASS.
- [ ] **Step 5: Commit** `feat(invoicing): period close, gapless finalization, upcoming invoice` (+ `docs/invoicing.md` period-close sequence diagram, ADR-9 grace window, ADR-10 gapless numbering via row lock) -> PR.

---

### Task 9: Re-rating and adjustment documents

**Files:** Create `invoicing/internal/RerateService.java`, `invoicing/internal/RerateJob.java`; Modify `invoicing/InvoicingApi.java` (add methods), `invoicing/internal/InvoicesController.java`; Test `invoicing/RerateTest.java`

**Interfaces:**
- Consumes: Task 8 internals, `UsageApi.receivedAfter`, `CatalogApi.effectiveForBilling`.
- Produces: `InvoicingApi.rerate(long periodId) -> Optional<InvoiceView>` (ADJUSTMENT or empty); `InvoicingApi.periodsNeedingRerate() -> List<Long>` (INVOICED periods with events `received_at > finalized_at` of their latest document, or whose segments' plan version has `correctedById` set after that document); REST `POST /v1/periods/{id}/rerate` (ADMIN) -> 201 with document or 204; `GET /v1/periods/{id}/documents`.
- Algorithm: lock period; new lines = `rate` with `effectiveForBilling` for each segment and current usage; already billed = sum of `amountMinor` and `quantity` per `(segmentId, meterCode-or-FLAT)` over all documents of the period; for each key, delta amount and delta quantity; keep keys with any non-zero delta; none -> empty; else one ADJUSTMENT document (next number), lines carry deltas (negative = credit), its own `rating_runs` row. Never touches existing documents.
- `RerateJob`: nightly `@Scheduled(cron = "${billing.invoicing.rerate-cron:0 30 2 * * *}")` -> rerate each of `periodsNeedingRerate()`.

- [ ] **Step 1: Write tests** (continue Task 8 scenario, January invoiced INV-000001 total 6050)
  - 1,000 late api_calls (occurred 20 Jan, received 5 Feb) -> rerate -> ADJUSTMENT `INV-000002` with one line quantity +1000, amount +50 (1000 x 500µ); original invoice unchanged (re-read, same total and hash).
  - then a correction of pro v1 lowering tier 3 from 500µ to 400µ -> rerate -> ADJUSTMENT `INV-000003` with one credit line, amount -60 (q = 16,000 -> 6,000 tier-3 units x -100µ = -600,000µ).
  - rerate again with nothing new -> empty, no number consumed (next finalize still gets the next consecutive number).
  - `periodsNeedingRerate` lists the period after a late event and not after its adjustment.
- [ ] **Step 2: Run** -> FAIL. **Step 3: Implement.** **Step 4: Run** `mvn -B -ntp verify` -> PASS.
- [ ] **Step 5: Commit** `feat(invoicing): re-rating with adjustment documents` (+ `docs/rerating.md` sequence diagram, ADR-11 adjustments not edits) -> PR.

---

### Task 10: Reconciliation and end-to-end scenario

**Files:** Create `reconciliation/*`, `reconciliation/internal/*`, `db/migration/V6__reconciliation.sql`; Test `reconciliation/ReconciliationTest.java`, `EndToEndBillingTest.java`

**Interfaces:**
- Consumes: `InvoicingApi.invoicedPeriodIds`, `documentsForPeriod`, `CustomersApi.segmentsOverlapping`, `UsageApi.totals`, `UsageApi.meterCodes`, `CatalogApi`.
- Produces: `enum ReconStatus { OK, MISMATCH, UNBILLED }`; `record ReconciliationRow(long periodId, long customerId, String meterCode, long rawQuantity, long billedQuantity, long diff, ReconStatus status)`; `ReconciliationApi.run(long periodId) -> List<ReconciliationRow>`, `ReconciliationApi.runAll() -> List<ReconciliationRow>` (stores results with `run_at`); REST `GET /v1/reconciliation?status=` , `POST /v1/reconciliation/run` (ADMIN). Nightly job after rerate (`0 0 3 * * *`).
- Raw = usage totals per segment summed per meter (for MAX meters: compare per segment, not summed). Billed = sum of line quantities across all documents per meter. Meter with usage but no price on any segment's plan -> UNBILLED; usage while no active segment (between cancel and period end) -> UNBILLED with `customerId`, `meterCode`, raw quantity.

- [ ] **Step 1: Write tests** - after Task 9 scenario before rerate: row `api_calls` raw 16,000 billed 15,000 diff 1,000 MISMATCH; after rerate: OK; event on a meter not priced -> UNBILLED; `EndToEndBillingTest`: 3 customers (one changes plan mid-month, one cancels), 2 months of events incl. duplicates and late events -> closeDue -> rerate job -> `runAll()` has no MISMATCH rows and documents numbered gaplessly.
- [ ] **Step 2: Run** -> FAIL. **Step 3: Implement.** **Step 4: Run** `mvn -B -ntp verify` -> PASS; JaCoCo `ingestion`, `rating`, `invoicing` >= 85% lines.
- [ ] **Step 5: Commit** `feat(reconciliation): usage vs billed report, end-to-end scenario` (+ `docs/reconciliation.md`, `docs/testing.md` with real counts and coverage, README "what works so far") -> PR.

---

## After this plan

Plan 2 (`docs/superpowers/plans/<date>-dashboard-simulator-deploy.md`): React dashboard per spec section 5, dashboard login against the Task 1 users, simulator, k6 ingestion and period-close benchmarks against the spec targets, Railway deploy, demo video, case-study README.
