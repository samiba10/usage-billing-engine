# Reconciliation

The report that proves **usage = invoiced**. For every invoiced period and meter it compares the raw usage
(from the stored events) with the quantity billed across all the period's documents - the invoice and every
adjustment.

| Status | Meaning | Typical cause | What to do |
|---|---|---|---|
| `OK` | billed = raw | - | - |
| `MISMATCH` | billed != raw | late events not yet re-rated | the nightly re-rating issues an adjustment; the next run is `OK` |
| `UNBILLED` | raw usage that no price covers | a meter the plan does not price; usage after a cancellation | a commercial decision: add a price, or accept it |

`diff = rawQuantity - billedQuantity`. Each row: `periodId, customerId, meterCode, rawQuantity,
billedQuantity, diff, status`.

## How it compares

- **Segment by segment.** Raw usage is `UsageApi.totals` over each segment clipped to the period; billed is the
  sum of line quantities for that segment and meter. A meter's row is `MISMATCH` if any segment disagrees.
  So `MAX` meters (seats) are compared per segment - peak 5 on one plan and peak 3 on the next is billed
  5 + 3 = 8 - never against the period-wide peak.
- **Priced or not** follows the segment's plan version as corrected (`effectiveForBilling`), like billing.
- **After a cancellation**: a cancelled subscription's last period ends at the cancellation. Usage from there
  to where the anniversary period would have ended is reported `UNBILLED`.
- A priced meter with no usage and a zero line gives an `OK` row with 0 / 0.

## Runs

- `ReconciliationApi.run(periodId)` - one INVOICED period (404 `period_not_found`, 409 `period_not_invoiced`).
- `ReconciliationApi.runAll()` - every INVOICED period; nightly at `billing.reconciliation.cron`
  (`0 0 3 * * *` UTC), after re-rating at 02:30.
- Every run is stored (`reconciliation_runs`, `reconciliation_rows`) with its `run_at`, so reports can be
  compared over time.

| Method | Path | Success | Errors |
|---|---|---|---|
| `GET` | `/v1/reconciliation?status=` | 200 rows of the latest full run (optionally one status) | 400 `validation_failed` (unknown status) |
| `POST` | `/v1/reconciliation/run` (ADMIN) | 200 rows of a new full run | - |

## Worked examples

From `ReconciliationTest` (plan `pro`, see [Invoicing](invoicing.md)):

| Scenario | Rows |
|---|---|
| 15,000 calls invoiced | `api_calls` 15,000 / 15,000 / 0 `OK` |
| + 1,000 late calls (received after the invoice) | `api_calls` 16,000 / 15,000 / 1,000 `MISMATCH` |
| after re-rating (`INV` adjustment +1,000) | `api_calls` 16,000 / 16,000 / 0 `OK` |
| 2,000 calls + 300 `storage_gb` (not priced on `pro`) | `api_calls` 2,000 / 2,000 / 0 `OK`; `storage_gb` 300 / 0 / 300 `UNBILLED` |
| cancelled 21 Jan; 2,000 calls before, 500 after | `api_calls` 2,000 / 2,000 / 0 `OK`; `api_calls` 500 / 0 / 500 `UNBILLED` |
| `seats` (MAX): peak 5 on `team`, plan change 16 Jan, peak 3 on `biz` | `seats` 8 / 8 / 0 `OK` |

## Limits

Only invoiced periods are reconciled. Usage of a customer who never had a subscription, or after the last
anniversary period of a cancelled one, is not in any period and so not in this report; the event explorer
(`GET /v1/explorer/events`, the dashboard's Events screen) shows it event by event as "Unbilled: no
subscription".
