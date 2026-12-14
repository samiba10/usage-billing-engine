# API

Base path `/v1`. HTTP Basic: `GET` needs `VIEWER` or `ADMIN`, everything else `ADMIN` - except `/v1/events`,
which takes the seller API key in `X-Api-Key` instead. Full schema:
`/v3/api-docs`, UI: `/swagger-ui.html`. Errors: `{"code", "message", "timestamp"}`.

## Catalog

| Method | Path | Success | Errors |
|---|---|---|---|
| `POST` | `/meters` | 201 meter | 400 `validation_failed`, 409 `meter_exists` |
| `GET` | `/meters` | 200 list | - |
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

## Common errors

| Status | Code | When |
|---|---|---|
| 400 | `validation_failed` | missing field, malformed JSON, unknown enum value |
| 401 | - | no or wrong credentials |
| 403 | - | `VIEWER` calling a write endpoint |
| 405 | - | method not supported (e.g. `PUT` on a plan version) |
| 422 | `amount_overflow` | money arithmetic would overflow a 64-bit integer |
