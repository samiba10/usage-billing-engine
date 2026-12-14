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

## Data model (ERD)

```mermaid
erDiagram
  PLANS ||--o{ PLAN_VERSIONS : has
  PLAN_VERSIONS ||--o{ PRICES : has
  PLAN_VERSIONS |o--o| PLAN_VERSIONS : "corrected by"
  METERS ||--o{ PRICES : "priced by"
  PRICES ||--o{ PRICE_TIERS : has
  CUSTOMERS ||--o{ SUBSCRIPTIONS : has
  SUBSCRIPTIONS ||--|{ SUBSCRIPTION_SEGMENTS : "split into"
  PLAN_VERSIONS ||--o{ SUBSCRIPTION_SEGMENTS : "priced by"
  CUSTOMERS ||--o{ USAGE_EVENTS : sends
  METERS ||--o{ USAGE_EVENTS : measures

  METERS { bigint id PK
    varchar code UK
    varchar unit
    varchar aggregation "SUM | MAX" }
  PLANS { bigint id PK
    varchar code UK
    varchar name }
  PLAN_VERSIONS { bigint id PK
    bigint plan_id FK
    int version "unique per plan"
    timestamptz effective_from
    boolean locked
    bigint corrects_id FK
    bigint corrected_by_id FK }
  PRICES { bigint id PK
    bigint plan_version_id FK
    int position
    varchar type "FLAT | PER_UNIT | TIERED | VOLUME | PACKAGE"
    bigint meter_id FK "null for FLAT"
    bigint amount_micros
    bigint package_size }
  PRICE_TIERS { bigint price_id PK
    int position PK
    bigint from_qty
    bigint to_qty "null = unbounded"
    bigint unit_price_micros
    bigint flat_fee_micros }
  CUSTOMERS { bigint id PK
    varchar external_ref UK
    varchar name }
  SUBSCRIPTIONS { bigint id PK
    bigint customer_id FK
    int anchor_day "1..31"
    timestamptz started_at
    timestamptz cancelled_at "null = running" }
  SUBSCRIPTION_SEGMENTS { bigint id PK
    bigint subscription_id FK
    bigint plan_version_id FK
    timestamptz from_at
    timestamptz to_at "null = open" }
  USAGE_EVENTS { bigint id PK
    bigint customer_id FK "unique with event_id"
    varchar event_id
    varchar meter_code FK
    bigint quantity ">= 0"
    timestamptz occurred_at
    timestamptz received_at
    char payload_hash "sha-256" }
```

## Security

| Path | Access |
|---|---|
| `/actuator/health`, `/v3/api-docs/**`, `/swagger-ui/**` | public |
| `/v1/events/**` | seller API key in `X-Api-Key` (`ApiKeyFilter`, constant-time compare; 401 `invalid_api_key`) |
| `GET /v1/**` | `VIEWER` or `ADMIN` (HTTP Basic) |
| other `/v1/**` | `ADMIN` |

Errors use one body: `{"code": "...", "message": "...", "timestamp": "..."}`. Overflow in money
arithmetic is `422 amount_overflow`; validation errors are `400 validation_failed`.
