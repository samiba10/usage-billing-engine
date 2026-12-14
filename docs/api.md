# API

Base path `/v1`. HTTP Basic: `GET` needs `VIEWER` or `ADMIN`, everything else `ADMIN`. Full schema:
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

## Common errors

| Status | Code | When |
|---|---|---|
| 400 | `validation_failed` | missing field, malformed JSON, unknown enum value |
| 401 | - | no or wrong credentials |
| 403 | - | `VIEWER` calling a write endpoint |
| 405 | - | method not supported (e.g. `PUT` on a plan version) |
| 422 | `amount_overflow` | money arithmetic would overflow a 64-bit integer |
