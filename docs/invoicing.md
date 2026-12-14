# Invoicing: periods, close and finalization

Every subscription is billed in **anniversary periods** ([Customers and billing periods](billing-periods.md)).
A period is `OPEN` while usage accrues and becomes `INVOICED` exactly once, when it is finalized into an
`INVOICE` document with a number from one gapless sequence: `INV-000001`, `INV-000002`, ...

## Lifecycle

```mermaid
stateDiagram-v2
  [*] --> OPEN: SubscriptionStarted / previous period finalized
  OPEN --> OPEN: SubscriptionCancelled (period ends at the cancellation)
  OPEN --> [*]: cancelled at or before its start (nothing to bill, period removed)
  OPEN --> INVOICED: finalize, once end + grace has passed
  INVOICED --> [*]
```

- `PeriodOpener` listens for `SubscriptionStarted` (`@ApplicationModuleListener`) and opens the first period.
  Each finalization opens the next one, unless the subscription is cancelled at or before the period's end.
- On `SubscriptionCancelled` the open period ends at the cancellation instant.
- `customers` asks invoicing where the open period starts (`OpenPeriodLookup`) and refuses plan changes and
  cancellations before it: an invoiced period is never rewritten.

## Close

```mermaid
sequenceDiagram
  participant S as Scheduler (every close-interval)
  participant C as PeriodCloser
  participant F as Finalizer (one transaction per period)
  participant DB as PostgreSQL
  participant R as RatingEngine
  S->>C: closeDue(now)
  C->>DB: OPEN periods with to + grace <= now
  loop each due period
    C->>F: finalizePeriod(id)
    F->>DB: SELECT ... FOR UPDATE (period row)
    alt already INVOICED
      F-->>C: the existing invoice
    else OPEN
      F->>DB: segments overlapping the period, usage totals per segment
      F->>R: rate(segments clipped to the period, plan versions, usage)
      F->>DB: UPDATE document_sequence ... RETURNING (row lock)
      F->>DB: INSERT document, lines, rating_run
      F->>DB: period -> INVOICED; INSERT next OPEN period
      F-->>C: the new invoice
    end
  end
```

A period that fails to finalize (e.g. `amount_overflow`) rolls back alone and stays `OPEN`; the others
are still closed and the failed one is retried on the next run. `POST /v1/periods/{id}/finalize` runs the
same `Finalizer` by hand and answers `409 grace_not_elapsed` before `to + grace`
([ADR-9](decisions.md#adr-9-grace-window-before-close)). `POST /v1/periods/close-due` (`ADMIN`) runs the whole
close job now and answers `{count, millis}`, for the dashboard, the simulator and the benchmarks.

## What gets billed

- Each segment that overlaps the period is clipped to it and rated with its plan version **as corrected**
  (`CatalogApi.effectiveForBilling`, [ADR-4](decisions.md#adr-4-price-change-new-version-correction-linked-version)):
  a correction made before the close is what the invoice shows.
- Usage per segment comes from `UsageApi.totals` over the clipped range; ranges are half-open, so an event
  at exactly the period end is billed in the next period.
- Flat fees are prorated over the **full anniversary period**, even when a cancellation cut the billing period
  short: a customer who leaves after 20 of 31 days pays 20/31 of the fee.
- A period with no usage is still invoiced (its flat fee, or a zero total).
- `rating_runs` keeps what the invoice was computed from: the inputs hash, the event count and the usage per
  segment (`totals_json`). [Re-rating](rerating.md) compares against it.
- `documents` and `document_lines` are insert-only; a database trigger refuses `UPDATE` and `DELETE`.

## Worked examples

Numbers asserted in `FinalizerTest` and `UpcomingInvoiceTest` (plans: `pro` = FLAT $49 + TIERED api_calls
`[0,1000) @ 0µ`, `[1000,10000) @ 1000µ`, `[10000,∞) @ 500µ`; `basic` = FLAT $19 + TIERED api_calls
`[0,500) @ 0µ`, `[500,∞) @ 2000µ`).

| Scenario | Lines (cents) | Total |
|---|---|---|
| `pro` from 2027-01-01, 15,000 calls in January, closed at 2027-02-02T00:00Z | FLAT 4900, TIERED 1150 | **6050**, `INV-000001` |
| same, at 2027-02-01T23:59:59Z | `closeDue` = 0, finalize = 409 `grace_not_elapsed` | - |
| `pro`, 6,000 calls; change to `basic` on 2027-01-11; 3,000 calls | pro FLAT 4900 x 10/31 = **1581**, TIERED 500; basic FLAT 1900 x 21/31 = **1287**, TIERED 500 | **3868** |
| `pro`, 2,000 calls at 2027-01-31T23:59:59Z, 20,000 at 2027-02-01T00:00Z | January: 4900 + 100 | **5000**; February upcoming **6300** |
| `pro`, cancelled 2027-01-21 | FLAT 4900 x 20/31 = **3161**, TIERED 0 | **3161** |
| `pro`, 15,000 calls, tier 3 corrected 500µ -> 400µ before the close | FLAT 4900, TIERED 1100 | **6000** |
| `pro`, 12,000 calls by 2027-01-10 | upcoming = later invoice: FLAT 4900, TIERED 1000 | **5900** |

## Upcoming invoice

`GET /v1/customers/{id}/invoices/upcoming` rates the customer's open period now, with the usage so far,
through the same `PeriodRater` as the close. It is not stored: `id` 0, `number` and `finalizedAt` null. For
the same events it has the same lines, total and inputs hash as the invoice the close produces later.

## Concurrency

`ConcurrentFinalizeTest` (its own database):

- 20 periods finalized from 4 threads at once -> numbers exactly `INV-000001` .. `INV-000020`, no gaps, no
  repeats.
- one period finalized by 2 threads at once -> one `INVOICE` row; both callers get the same document.

The numbers come from a one-row table, not a database sequence ([ADR-10](decisions.md#adr-10-gapless-numbers-from-a-locked-row)).

## Configuration

| Property | Default | Meaning |
|---|---|---|
| `billing.invoicing.grace` | `PT24H` | late events still land on the period's own invoice until `to + grace` |
| `billing.invoicing.close-interval` | `PT1M` | delay between close runs |
| `billing.invoicing.rerate-cron` | `0 30 2 * * *` (UTC) | when the nightly [re-rating](rerating.md) runs |
| `billing.invoicing.scheduler.enabled` | `true` | both jobs; the tests turn it off and call `closeDue` / `rerate` themselves |

!!! note "Known limit"
    Module events have no persistent publication registry yet: `PeriodOpener` runs right after the
    subscription's transaction commits. If it failed, the subscription would have no open period until it is
    opened again. A registry (`spring-modulith-starter-jdbc`) would retry it.
