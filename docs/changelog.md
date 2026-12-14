# Changelog

Documentation is updated in the same commit as the code it describes.

| Step | Code | Docs |
|---|---|---|
| 0 | - | `CLAUDE.md` and repo skills (`verify`, `ship-pr`, `docs-sync`, `money-review`, `billing-scenario-test`, `new-migration`) |
| 1 | Project skeleton: Spring Boot 4 + Spring Modulith app, `ModularityTest`, `Clock` bean, `ApiError` + `GlobalExceptionHandler`, HTTP Basic security (admin / viewer), OpenAPI, Flyway baseline, Dockerfile + compose, Makefile, CI (verify, docker build, docs) | README, docs site, decisions (ADR-1 to ADR-3), architecture (module map, security) |
| 2 | `Money`: micros-to-cents and division rounded half away from zero (no overflow in the rounding step), exact multiply | money (units, rounding examples, overflow) |
| 3 | Catalog: meters, plans, immutable numbered versions, prices (FLAT, PER_UNIT, TIERED, VOLUME, PACKAGE) with tiers, `PlanValidator`, lock, corrections linked both ways, `CatalogApi` (`effectiveForBilling`, `latest`), V2 migration; malformed JSON -> 400 `validation_failed` | catalog, API, ADR-4, architecture (ERD) |
| 4 | Customers, subscriptions and segments; `BillingCalendar` (anniversary, UTC, anchor-day clamping); `CustomersApi`; `OpenPeriodLookup` port; `SubscriptionStarted` / `PlanChanged` / `SubscriptionCancelled` events; `CatalogApi.versionEffectiveAt`; V3 migration | billing periods, API, ADR-5, architecture (ERD), catalog |
| 5 | Ingestion: `IngestionPort`, idempotent `INSERT ... ON CONFLICT DO NOTHING` on `(customer, eventId)`, DUPLICATE vs CONFLICT by payload hash, per-event rejections, 5-minute future tolerance, batch 1..1,000, `X-Api-Key` filter, `Hashing`, V4 migration | ingestion (sequence diagram), API, ADR-6, architecture (ERD, security) |
| 6 | Usage totals: `UsageApi` (`totals` with SUM or MAX per meter, `receivedAfter`, `meterCodes`), one grouped `JdbcClient` query, half-open ranges, 64-bit overflow -> `ArithmeticException` | usage |
| 7 | Rating engine: pure `RatingEngine.rate` (PER_UNIT, TIERED with tier flat fees, VOLUME, PACKAGE, FLAT prorated by seconds), exact micros rounded once per line, tiers restart per segment, deterministic order, `InputsHash`; jqwik property tests | rating, ADR-7, ADR-8 |
| 8 | Invoicing: billing periods (open on `SubscriptionStarted`, cut at cancellation), `closeDue` after a grace window, `Finalizer` in one transaction (period row lock, gapless `INV-000001` numbers from a locked row, document + lines + rating run, next period), billing follows price corrections, flat fee prorated over the full anniversary period, upcoming invoice, REST, insert-only documents (trigger), V5 migration | invoicing, API, ADR-9, ADR-10, architecture (ERD), billing periods |
| 9 | Re-rating: `rerate` bills the difference with everything already billed for the period (per segment and meter) as one `ADJUSTMENT` from the same gapless sequence, or nothing; `periodsNeedingRerate` (late events, new corrections); nightly `RerateJob`; REST rerate (201/204) and period documents; V6 migration (signed adjustment quantities) | rerating, invoicing, API, ADR-11 |
