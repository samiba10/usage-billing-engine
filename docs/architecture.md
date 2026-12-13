# Architecture

One deployable Spring Boot app (Java 21, Spring Boot 4) on PostgreSQL 16. Modules are enforced by
Spring Modulith: a module calls only another module's top-level API package, and reacts to other modules
through application events. `ModularityTest` checks this on every build ([ADR-1](decisions.md#adr-1-modular-monolith-with-spring-modulith)).

## Module map

```mermaid
flowchart LR
  web[web<br/>REST, API key, dashboard auth]
  catalog[catalog<br/>meters, plans, versions, prices]
  customers[customers<br/>subscriptions, segments]
  ingestion[ingestion<br/>usage events, idempotency]
  usage[usage<br/>totals per segment and meter]
  rating[rating<br/>pure pricing engine]
  invoicing[invoicing<br/>periods, close, numbers, adjustments, re-rating]
  reconciliation[reconciliation<br/>usage vs invoiced]

  customers -->|read| catalog
  ingestion -->|validate| customers
  ingestion -->|validate| catalog
  usage -->|read events| ingestion
  invoicing --> customers
  invoicing --> usage
  invoicing --> rating
  reconciliation --> usage
  reconciliation --> invoicing
  web --> catalog & customers & ingestion & usage & invoicing & reconciliation
```

`rating` takes all its inputs as arguments and does no I/O. `shared` (money arithmetic, error body,
clock) is used by every module and is left out of the diagram.

## Security

| Path | Access |
|---|---|
| `/actuator/health`, `/v3/api-docs/**`, `/swagger-ui/**` | public |
| `/v1/events/**` | seller API key (added with ingestion; open until then) |
| `GET /v1/**` | `VIEWER` or `ADMIN` (HTTP Basic) |
| other `/v1/**` | `ADMIN` |

Errors use one body: `{"code": "...", "message": "...", "timestamp": "..."}`. Overflow in money
arithmetic is `422 amount_overflow`; validation errors are `400 validation_failed`.
