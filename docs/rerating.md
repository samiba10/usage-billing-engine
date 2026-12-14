# Re-rating and adjustments

A finalized invoice never changes. When a period would bill differently today - usage arrived after its
invoice, or a price it used was corrected - re-rating bills **the difference** on a new `ADJUSTMENT`
document, numbered from the same gapless sequence as invoices ([ADR-11](decisions.md#adr-11-adjustments-not-edits)).

## When a period needs it

`InvoicingApi.periodsNeedingRerate()` lists INVOICED periods with either:

- **late events**: events that occurred in the period and were received after its latest document
  (`UsageApi.receivedAfter`), or
- **a new correction**: a segment whose plan version, followed through its corrections
  (`CatalogApi.effectiveForBilling`), is not the version its latest rating used (`rating_runs.totals_json`
  keeps `ratedVersionId` per segment).

A period drops off the list as soon as an adjustment covers what changed. The nightly `RerateJob`
(`billing.invoicing.rerate-cron`, default `0 30 2 * * *` UTC) re-rates each listed period in its own
transaction; one failing period is logged and retried the next night. `POST /v1/periods/{id}/rerate` does
the same for one period by hand. `POST /v1/periods/rerate-due` (`ADMIN`) runs the same
loop now and answers `{count, millis}`, `count` being the adjustments issued.

## How

```mermaid
sequenceDiagram
  participant J as RerateJob / POST rerate
  participant S as RerateService (one transaction)
  participant DB as PostgreSQL
  participant R as RatingEngine
  J->>S: rerate(periodId)
  S->>DB: SELECT ... FOR UPDATE (period row); must be INVOICED
  S->>R: rate the period again: today's usage, corrected plan versions
  S->>DB: lines of every document of the period (invoice + adjustments)
  S->>S: per (segment, meter or FLAT): delta quantity, delta amount
  alt no delta
    S-->>J: empty (no document, no number taken)
  else some delta
    S->>DB: UPDATE document_sequence ... RETURNING
    S->>DB: INSERT ADJUSTMENT + delta lines + rating_run
    S-->>J: the adjustment
  end
```

- "Already billed" sums **all** documents of the period, so a second adjustment only carries what changed
  since the first.
- A line is kept when its quantity or amount differs. Negative amounts are credits; a price that disappeared
  from the plan gives a line that credits everything it billed.
- The lock order is the same as finalization (period row, then sequence row), so the two cannot deadlock.

## Worked example

`RerateTest`, continuing the Task 8 scenario: `pro` from 2027-01-01, 15,000 api_calls in January.

| Step | Document | Lines | Total |
|---|---|---|---|
| close at 2027-02-02 | `INV-000001` INVOICE | FLAT 4900, TIERED 1150 | **6050** |
| 1,000 calls occurred 20 Jan, received 5 Feb -> rerate | `INV-000002` ADJUSTMENT | api_calls **+1000** units, **+50** (1,000 x 500µ) | **+50** |
| pro v1 corrected: tier 3 500µ -> 400µ -> rerate | `INV-000003` ADJUSTMENT | api_calls **0** units, **-60** (6,000 tier-3 units x -100µ) | **-60** |
| rerate again, nothing new | none | - | - |
| February closes | `INV-000004` INVOICE | | |

The customer has been billed 6050 + 50 - 60 = **6040** for January: exactly what January costs today
(16,000 calls at the corrected price). `INV-000001` still reads 6050 with its original inputs hash.

Each adjustment line explains itself, e.g. the credit:

```text
billed 16000 units / 1200¢, now 16000 units / 1140¢: 0-999 x 1000 @ 0µ; 1000-9999 x 9000 @ 1000µ; 10000+ x 6000 @ 400µ
```

## REST

| Method | Path | Success | Errors |
|---|---|---|---|
| `POST` | `/v1/periods/{id}/rerate` (ADMIN) | 201 the ADJUSTMENT, or 204 when nothing changed | 404 `period_not_found`, 409 `period_not_invoiced` |
| `GET` | `/v1/periods/{id}/documents` | 200 invoice and adjustments, in number order | 404 `period_not_found` |
