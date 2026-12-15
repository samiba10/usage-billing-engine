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
  usage -->|meter aggregation| catalog
  usage -->|customer exists| customers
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
  SUBSCRIPTIONS ||--o{ BILLING_PERIODS : "billed in"
  BILLING_PERIODS ||--o{ DOCUMENTS : "finalized as"
  DOCUMENTS ||--|{ DOCUMENT_LINES : has
  SUBSCRIPTION_SEGMENTS ||--o{ DOCUMENT_LINES : "priced in"
  PRICES ||--o{ DOCUMENT_LINES : "priced by"
  DOCUMENTS ||--|| RATING_RUNS : "computed by"
  RECONCILIATION_RUNS ||--o{ RECONCILIATION_ROWS : found
  BILLING_PERIODS ||--o{ RECONCILIATION_ROWS : "checked in"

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
    char payload_hash "sha-256"
    int duplicate_count "repeats with the same payload" }
  BILLING_PERIODS { bigint id PK
    bigint subscription_id FK "unique with period_from"
    bigint customer_id FK
    timestamptz period_from
    timestamptz period_to
    varchar state "OPEN | INVOICED"
    timestamptz finalized_at }
  DOCUMENTS { bigint id PK
    varchar number UK "INV-000001, gapless"
    varchar type "INVOICE | ADJUSTMENT"
    bigint period_id FK "one INVOICE per period"
    bigint customer_id FK
    bigint total_minor
    timestamptz finalized_at
    char inputs_hash "sha-256" }
  DOCUMENT_LINES { bigint id PK
    bigint document_id FK
    int line_no
    bigint segment_id FK
    bigint price_id FK
    bigint quantity
    bigint amount_minor
    text explanation }
  RATING_RUNS { bigint id PK
    bigint period_id FK
    bigint document_id FK
    char inputs_hash
    bigint event_count
    jsonb totals_json }
  DOCUMENT_SEQUENCE { int id PK "always 1"
    bigint next_value }
  RECONCILIATION_RUNS { bigint id PK
    timestamptz run_at
    bigint period_id FK "null = all periods" }
  RECONCILIATION_ROWS { bigint id PK
    bigint run_id FK
    bigint period_id FK
    bigint customer_id FK
    varchar meter_code
    bigint raw_quantity
    bigint billed_quantity
    bigint diff "raw - billed"
    varchar status "OK | MISMATCH | UNBILLED" }
```

`documents` and `document_lines` are insert-only: a trigger refuses `UPDATE` and `DELETE`.

## Security

| Path | Access |
|---|---|
| `/actuator/health`, `/v3/api-docs/**`, `/swagger-ui/**` | public |
| `GET` on anything else outside `/v1` and `/actuator` (dashboard files and routes, ADR-12) | public |
| `/v1/events/**` | seller API key in `X-Api-Key` (`ApiKeyFilter`, constant-time compare; 401 `invalid_api_key`) |
| `GET /v1/**` | `VIEWER` or `ADMIN` (HTTP Basic) |
| other `/v1/**` | `ADMIN` |

A `401` for a request with `X-Requested-With: XMLHttpRequest` (the dashboard) has no `WWW-Authenticate`
header, so the browser never shows its own login box; other clients get the Basic challenge
([Dashboard](dashboard.md)).

Errors use one body: `{"code": "...", "message": "...", "timestamp": "..."}`. Overflow in money
arithmetic is `422 amount_overflow`; validation errors are `400 validation_failed`.
