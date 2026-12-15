# API

Base path `/v1`. HTTP Basic: `GET` needs `VIEWER` or `ADMIN`, everything else `ADMIN` - except `/v1/events`,
which takes the seller API key in `X-Api-Key` instead. Full schema:
`/v3/api-docs`, UI: `/swagger-ui.html`. Errors: `{"code", "message", "timestamp"}`.

## Session

| Method | Path | Success | Errors |
|---|---|---|---|
| `GET` | `/me` | 200 `{username, role}` (`ADMIN` or `VIEWER`) | 401 |

Used by the dashboard to sign in ([Dashboard](dashboard.md)).

## Catalog

| Method | Path | Success | Errors |
|---|---|---|---|
| `POST` | `/meters` | 201 meter | 400 `validation_failed`, 409 `meter_exists` |
| `GET` | `/meters` | 200 list | - |
| `GET` | `/plans` | 200 `[{code, name, versions}]` by code (`versions` counts corrections too) | - |
| `POST` | `/plans` | 201 `{code, name}` | 400 `validation_failed`, 409 `plan_exists` |
| `POST` | `/plans/{code}/versions` | 201 version | 400 `invalid_plan` / `validation_failed`, 404 `plan_not_found` |
| `GET` | `/plans/{code}/versions` | 200 list, by number | 404 `plan_not_found` |
| `GET` | `/plans/{code}/versions/{n}` | 200 version | 404 `plan_not_found`, `version_not_found` |
| `POST` | `/plans/{code}/versions/{n}/corrections` | 201 the correcting version | 400 `invalid_plan`, 404, 409 `version_not_locked`, `version_already_corrected` |

Request and response shapes: [Catalog](catalog.md).

## Customers and subscriptions

| Method | Path | Body | Success | Errors |
|---|---|---|---|---|
| `POST` | `/customers` | `{externalRef, name}` | 201 customer | 400, 409 `customer_exists` |
| `GET` | `/customers` | - | 200 list | - |
| `GET` | `/customers/{id}` | - | 200 customer + subscriptions with segments | 404 `customer_not_found` |
| `GET` | `/customers/{id}/usage?from=&to=` | - | 200 `{byMeter: {meter: SUM or MAX}, eventCount}` for `[from, to)`, by occurrence time | 400 `validation_failed` (missing, unparsable or `from >= to`), 404 `customer_not_found` |
| `GET` | `/segments?planVersionId=` | - | 200 segments on the version (`{id, subscriptionId, customerId, planVersionId, from, to}`), open ones first, then newest | 400 `validation_failed` (missing) |
| `POST` | `/customers/{id}/subscriptions` | `{planCode, startAt?}` | 201 subscription | 404, 409 `subscription_exists`, 422 `no_version_in_effect` |
| `POST` | `/subscriptions/{id}/plan-changes` | `{planCode, effectiveAt?}` | 200 subscription | 404, 409 `subscription_cancelled`, 422 `invalid_change_time` / `change_in_closed_period` / `same_plan_version` / `no_version_in_effect` |
| `POST` | `/subscriptions/{id}/cancel` | `{at?}` | 200 subscription | 404, 409 `subscription_cancelled`, 422 `invalid_change_time` / `change_in_closed_period` |

Omitted instants mean now. Rules: [Customers, subscriptions and billing periods](billing-periods.md).

## Usage events (API key)

| Method | Path | Body | Success | Errors |
|---|---|---|---|---|
| `POST` | `/events` | `{events: [{eventId, customerRef, meterCode, quantity, occurredAt}, ...]}` (1..1,000) | 200 `{results: [{eventId, status, reason}]}` in input order | 400 `batch_size` / `validation_failed`, 401 `invalid_api_key` |
| `POST` | `/events/one` | one event | 202 `ACCEPTED` / `DUPLICATE` | 409 `CONFLICT`, 422 `REJECTED`, 400, 401 |

Statuses and reasons: [Ingestion](ingestion.md).

## Invoices and periods

| Method | Path | Body | Success | Errors |
|---|---|---|---|---|
| `GET` | `/invoices?customerId=` | - | 200 documents of the customer, in number order | 404 `customer_not_found` |
| `GET` | `/invoices?limit=` | - | 200 the newest documents of all customers, newest number first; `limit` 1..500, default 100 | 400 `validation_failed` |
| `GET` | `/customers/{id}/periods` | - | 200 the customer's billing periods (`{id, subscriptionId, customerId, from, to, state, finalizedAt}`), newest first | 404 `customer_not_found` |
| `GET` | `/invoices/{number}` | - | 200 document with lines | 404 `invoice_not_found` |
| `GET` | `/customers/{id}/invoices/upcoming` | - | 200 the open period rated now (`number`, `finalizedAt` null; `id` 0) | 404 `customer_not_found` / `no_open_period`, 422 `amount_overflow` |
| `POST` | `/periods/{id}/finalize` | - | 200 the invoice (the existing one if already finalized) | 404 `period_not_found`, 409 `grace_not_elapsed`, 422 `amount_overflow` |
| `POST` | `/periods/{id}/rerate` | - | 201 the ADJUSTMENT, or 204 when nothing changed | 404 `period_not_found`, 409 `period_not_invoiced`, 422 `amount_overflow` |
| `GET` | `/periods/{id}/documents` | - | 200 invoice and adjustments, in number order | 404 `period_not_found` |
| `POST` | `/periods/close-due` | - | 200 `{count, millis}`: runs the close job now (`count` = periods finalized) | - |
| `POST` | `/periods/rerate-due` | - | 200 `{count, millis}`: runs the re-rate job now (`count` = adjustments issued) | - |

The two job triggers are `ADMIN` only. They run the same code as the scheduled jobs, for the dashboard's
"Run now" buttons, the simulator and the benchmarks. `millis` is the wall time of the run.

## Reconciliation

| Method | Path | Body | Success | Errors |
|---|---|---|---|---|
| `GET` | `/reconciliation?status=` | - | 200 rows of the latest full run, optionally one status (`OK`, `MISMATCH`, `UNBILLED`) | 400 `validation_failed` |
| `POST` | `/reconciliation/run` | - | 200 rows of a new full run (ADMIN) | - |

Rules: [Reconciliation](reconciliation.md).

## Event explorer

| Method | Path | Body | Success | Errors |
|---|---|---|---|---|
| `GET` | `/explorer/events?customerId=&eventId=&limit=` | - | 200 the customer's events, newest `occurredAt` first: `{eventId, meterCode, quantity, occurredAt, receivedAt, duplicateCount, late, unbilledReason, periodId}`; `eventId` is a prefix (matched literally, `%` and `_` included), `limit` 1..500 (default 100) | 400 `validation_failed` (no `customerId`, bad `limit`), 404 `customer_not_found` |

Flags are derived when read ([ADR-6](decisions.md#adr-6-late-and-unbilled-are-derived-not-stored)):

- `periodId`: the subscription's billing period containing `occurredAt`, or null (none, or not opened yet).
- `late`: that period is `INVOICED` and the event arrived after it was finalized (`receivedAt >
  finalizedAt`), so only a re-rate bills it.
- `unbilledReason`: `no_subscription` when no segment of the customer contains `occurredAt` (before the
  start, after a cancellation); `meter_not_priced` when the segment's plan, after its corrections, has no
  price for the meter; otherwise null.

## Common errors

| Status | Code | When |
|---|---|---|
| 400 | `validation_failed` | missing field or required query parameter, malformed JSON, unknown enum value or unparsable query value |
| 401 | - | no or wrong credentials (no `WWW-Authenticate` header when the request has `X-Requested-With: XMLHttpRequest`) |
| 403 | - | `VIEWER` calling a write endpoint |
| 405 | - | method not supported (e.g. `PUT` on a plan version) |
| 422 | `amount_overflow` | money arithmetic would overflow a 64-bit integer |
