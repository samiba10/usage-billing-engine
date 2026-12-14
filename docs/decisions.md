# Decisions (ADRs)

## ADR-1: Modular monolith with Spring Modulith

**Context.** The project must show billing correctness in about two weeks. Three options were weighed:
one app with strict modules; microservices over Kafka (ingest / rating / invoicing); or one app with Kafka
for ingestion only.

**Decision.** One Spring Boot app split into modules (`catalog`, `customers`, `ingestion`, `usage`,
`rating`, `invoicing`, `reconciliation`, `web`, `shared`). A module's API is its top-level package;
internals stay in `internal`. Reactions between modules use application events. `ModularityTest`
(`ApplicationModules.verify()`) fails the build on a boundary break or a cycle.

**Consequences.** One database transaction keeps close and finalization simple and consistent, and the
effort goes into billing logic rather than plumbing. It is deliberately not microservices (Grand Hotel
already shows that). Ingestion sits behind `IngestionPort`, so a Kafka adapter can be added later with a
before/after benchmark.

## ADR-2: Integer money, unit prices in micro-dollars

**Context.** Unit prices can be below a cent (for example $0.0004 per API call). Floating point loses
cents, and rounding at different points gives totals that do not add up.

**Decision.** Amounts are `BIGINT` cents. Unit prices are `BIGINT` micro-dollars (1 USD = 1,000,000;
1 cent = 10,000 micros). Line totals are computed exactly in micros and rounded once per line to cents,
half away from zero. `Math.multiplyExact` / `addExact` everywhere: overflow throws and maps to HTTP 422
`amount_overflow`; it never wraps. No `float`, `double` or `BigDecimal` in money or quantity code.

**Consequences.** Totals are exact and reproducible, which re-rating and reconciliation depend on. Every
variable names its unit (`...Minor`, `...Micros`). Single currency (USD).

## ADR-3: Real PostgreSQL in tests (Testcontainers), no H2

**Context.** Idempotent ingestion uses `ON CONFLICT`, period close uses row locks, and usage totals are SQL
aggregations. H2 emulates PostgreSQL only partly, so a green H2 test could hide a production bug.

**Decision.** Every integration test runs on PostgreSQL 16 started by Testcontainers
(`PostgresTestConfig`, `@ServiceConnection`). Flyway applies all migrations from scratch in each run.

**Consequences.** Tests need Docker (locally and in CI) and take a few seconds longer to start. In
exchange, they test the SQL that runs in production.

## ADR-4: Price change = new version; correction = linked version

**Context.** Invoices must be reproducible: re-rating a period months later has to find the exact prices
it was billed with. But prices change, and sometimes a price in use turns out to be wrong.

**Decision.** A plan version is immutable once a subscription uses it (locked). A planned price change is a
new version with a later `effectiveFrom`. A mistake in a locked version is fixed by a **correction**: a new
version with the same `effectiveFrom`, linked both ways (`corrects_id`, `corrected_by_id`). Billing follows
the chain to its last link (`effectiveForBilling`); re-rating then issues adjustment documents for the
difference. A version can be corrected once; a second fix corrects the correction. Corrections of unlocked
versions are refused: nothing was billed yet, so a plain new version is the right tool.

**Consequences.** Nothing is ever overwritten, so every invoice can be traced to the prices it used, and a
correction is visible in the history. The cost is a chain lookup when billing, and a `latest` query that
skips corrected versions so that a correction of an old version never shadows a later price change.

**Alternative rejected.** Editing prices in place with an audit table: simpler writes, but re-rating would
have to rebuild old prices from the audit log, and a missed audit row silently breaks reproducibility.

## ADR-5: Anniversary billing in UTC

**Context.** Periods can follow the calendar month (everyone billed on the 1st, first period prorated) or
the subscription's own start date (anniversary). Time zones add another choice.

**Decision.** Anniversary billing: a period starts on the subscription's anchor day (its start's day of
month) at the start's time of day, all in UTC. When the anchor day does not exist in a month, it clamps to
the last day (Jan 31 -> Feb 28 -> Mar 31). Periods are half-open `[from, to)`.

**Consequences.** No partial first period, which keeps proration only for real plan changes. Close jobs are
spread over the month instead of all on the 1st. UTC avoids daylight-saving gaps and double hours, at the cost
of a boundary that may fall in the evening of the customer's local day - acceptable for a single-seller,
API-billing product. Clamping must be tested at month ends, in leap years and at year rollover
(`BillingCalendarTest`).

## ADR-6: Late and unbilled are derived, not stored

**Context.** An event can arrive after its period was invoiced (late), or for a customer with no subscription
or a meter with no price at `occurredAt` (unbilled). Ingestion could stamp those flags on the row, but to know
them it would have to ask `invoicing` (is the period closed?) and `customers` / `catalog` at write time -
and `invoicing` itself reads usage, which would make a module cycle.

**Decision.** `usage_events` stores only what the seller sent, plus `received_at` and the payload hash.
Invoicing derives "late" (event in a period that has an invoice) and reconciliation derives "unbilled"
(event outside any priced segment) when they read.

**Consequences.** Ingestion stays fast and depends only on lookups (customer exists, meter exists). A flag can
never go stale: if a plan change later makes an event billable, the next read sees it. The cost is a join in
the readers, which the `(customer_id, meter_code, occurred_at)` index serves.

## ADR-7: Tiers restart per segment

**Context.** A plan change mid-period splits the period into segments, each priced by its own plan version.
Graduated tiers could either start from zero in each segment, or continue counting from where the previous
segment stopped ("tiers continue across the period").

**Decision.** Tiers restart in every segment. Each segment is rated on its own usage against its own plan
version's tiers.

**Consequences.** Each segment's lines depend only on that segment, so rating stays a simple pure function,
lines can be explained on their own, and re-rating one corrected version touches only its segments. Continuing
tiers would need a rule for two different tier tables (which tier does unit 12,001 of the new plan land in?).
The cost: a customer who changes plan mid-period may pay more for the free or expensive first tier twice
(12,000 + 12,000 calls on `pro` = 2000¢ instead of 1600¢ for one 24,000-call line). This is documented to
customers and covered by `RatingEngineTest.tiersRestartPerSegment`.

## ADR-8: Flat fee in arrears, prorated by seconds

**Context.** A plan's recurring fee can be charged at the start of a period (in advance) or at its close
(in arrears), and a segment shorter than the period needs a share of it.

**Decision.** Flat fees are billed in arrears, on the period's invoice, together with the usage of the same
period. A segment pays `divRoundHalfAway(feeCents x segmentSeconds, periodSeconds)`, with the fee first taken
in whole cents (`microsToMinor`).

**Consequences.** One invoice per period, no credit notes for mid-period cancellations or downgrades, and no
need to guess next period's plan. Seconds avoid rounding to days: a change at 15:00 is charged to the second.
Rounding each segment once means N segments can differ from the full fee by up to N - 1 cents in total
(property-tested). Months of different length make a day worth different amounts; that is the anniversary
period, not a calendar-day price.

## ADR-9: Grace window before close

**Context.** Usage events arrive late: a seller batches them, a network retries. If a period is invoiced the
moment it ends, every late event needs a correction document afterwards.

**Decision.** A period is finalized only once `to + grace` has passed (`billing.invoicing.grace`, default
`PT24H`). The close job runs every minute and picks up due periods; a manual finalize before then is refused
with `409 grace_not_elapsed`.

**Consequences.** Events up to a day late are billed on the period's own invoice, with no adjustment. The
invoice appears a day after the period ends - normal for usage billing. Events later than the grace window are
still counted: re-rating bills them on an adjustment document (ADR-11). The window is a trade-off a seller can
tune; a longer one delays every invoice for everyone.

## ADR-10: Gapless numbers from a locked row

**Context.** Invoice numbers must have no gaps and no repeats (an auditor reads a gap as a deleted invoice).
A PostgreSQL sequence is fast but not transactional: a rolled-back finalization burns its number.

**Decision.** One table `document_sequence` with one row. Inside the finalizing transaction,
`update document_sequence set next_value = next_value + 1 where id = 1 returning next_value - 1` takes the
number; the row stays locked until commit, so a rollback gives the number back. Invoices and adjustments share
the sequence (`INV-%06d`). The period row is locked first (`SELECT ... FOR UPDATE`), the sequence row second,
always in that order, so finalizations cannot deadlock.

**Consequences.** Numbering is serialized: finalizations commit one at a time while they hold the row. That
costs throughput, but a close run handles each period in milliseconds and runs in the background, so it is
acceptable for this scale. Proven by `ConcurrentFinalizeTest` (20 periods, 4 threads, `INV-000001..000020`) and
by `FinalizerTest` (a failed finalization takes no number).

## ADR-11: Adjustments, not edits

**Context.** After a period is invoiced, two things can change what it should have cost: usage that arrives
after the grace window, and a correction of a price it used. The invoice could be edited and re-sent, or
voided and re-issued, or left alone with a separate document for the difference.

**Decision.** Finalized documents are never changed (a database trigger refuses it). Re-rating rates the
period again and issues one `ADJUSTMENT` document for the difference with everything already billed for the
period, per segment and meter. It takes the next number from the same gapless sequence. No difference, no
document and no number.

**Consequences.** Every number ever sent to a customer stays true to what it said; the history of a period is
its documents in number order, and their totals add up to what the period costs today. Auditors and the
reconciliation report (Task 10) can rely on that. The cost: a customer may get several small documents for one
period, and credits are negative documents rather than a cleaner re-issued invoice. Voiding and re-issuing was
rejected because it breaks "a number never changes meaning"; editing in place because it destroys evidence.

## ADR-12: The dashboard is served by the app

**Context.** The React dashboard needs a host. It could be a separate static site (GitHub Pages, a CDN, its
own Railway service) that calls the API from another origin, or files inside the Spring Boot jar served from
the same origin as the API.

**Decision.** Same origin. A `node:22` stage in the `Dockerfile` builds `frontend/` and the jar serves the
result from `classpath:/static`. `SpaForwardingController` forwards client-side routes (paths without a dot,
outside `/v1`, `/actuator`, `/v3`, `/swagger-ui`, `/assets`, `/error`) to `/index.html`. The dashboard signs
in with the existing HTTP Basic users through `GET /v1/me` and keeps the credentials in `sessionStorage`.
Its calls carry `X-Requested-With: XMLHttpRequest`, so a wrong password gets a plain `401` without
`WWW-Authenticate` (Spring Security's `httpBasic()` default for such requests, pinned by
`MeControllerTest`).

**Consequences.** One deployable, one URL, no CORS, and no second set of users or tokens. A dashboard
release is an app release, which is fine for one team. A `make ui` dev server (Vite, proxying `/v1` to
:8080) keeps hot reload during development. The image build needs Node as well as Maven. Basic credentials
sit in `sessionStorage` for the tab's life. That is acceptable for a demo with dev users, but a real
deployment would put sign-in behind an identity provider (OIDC) and session cookies.
