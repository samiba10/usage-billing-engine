# Usage totals

`UsageApi` answers "how much did this customer use in `[from, to)`?" from the raw events that ingestion stored.
Invoicing calls it once per segment; reconciliation calls it to compare usage with what was billed.

## Aggregation per meter

| Meter aggregation | Total in the range | Example events | Total |
|---|---|---|---|
| `SUM` (e.g. `api_calls`) | sum of quantities | 100, 200, 300 | **600** |
| `MAX` (e.g. `seats`) | the peak quantity | 3, 7, 5 | **7** |

One grouped SQL query returns both `sum` and `max` per meter; the meter's aggregation (from the catalog)
picks which one counts:

```sql
select meter_code, sum(quantity)::bigint as sum, max(quantity) as max, count(*) as count
from usage_events
where customer_id = :customerId and occurred_at >= :from and occurred_at < :to
group by meter_code
```

The index `(customer_id, meter_code, occurred_at)` serves it.

## REST

`GET /v1/customers/{id}/usage?from=&to=` (`VIEWER` or `ADMIN`) returns `UsageTotals` for `[from, to)` over
the same query billing uses, for the dashboard's usage panel. `from` must be before `to` (else `400
validation_failed`), and an unknown customer is `404 customer_not_found`.

## Rules

- Ranges are **half-open**: an event at exactly `from` counts; an event at exactly `to` belongs to the next
  range. A period or segment boundary therefore never counts an event twice, or not at all.
- A meter with no events in the range is absent from `byMeter` (not `0`); `eventCount` counts every event.
- A `SUM` beyond 64 bits raises `ArithmeticException` (HTTP 422 `amount_overflow`), never a wrapped number.
- `receivedAfter(customerId, from, to, t)` counts events in the range that **arrived** after `t`: after an
  invoice is finalized at `t`, a non-zero count means late events and a re-rate is due.
- `meterCodes(customerId, from, to)` lists meters that have events in the range, including ones the plan
  does not price - reconciliation reports those as unbilled.
