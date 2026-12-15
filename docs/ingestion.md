# Ingestion

Usage events arrive at `POST /v1/events` (a batch of 1 to 1,000) or `POST /v1/events/one`, authenticated by
the seller's API key in `X-Api-Key`. Every event is stored **at most once**: the idempotency key is
`(customer, eventId)`, enforced by the database, so it holds under retries and concurrent senders.

## Outcome per event

| Status | Meaning | Stored | Reason |
|---|---|---|---|
| `ACCEPTED` | new event | yes | - |
| `DUPLICATE` | same key, same payload as before | no (already there); its `duplicate_count` goes up by 1 | - |
| `CONFLICT` | same key, **different** payload; the first one stands | no | `payload_differs` |
| `REJECTED` | invalid | no | `blank_event_id`, `event_id_too_long` (> 128), `negative_quantity`, `future_event`, `unknown_meter`, `unknown_customer` |

- The payload is `meterCode | quantity | occurredAt` (epoch millis), compared by SHA-256.
- Quantity `0` is accepted; negative is rejected.
- `occurredAt` may be up to 5 minutes ahead of the server clock (`billing.ingestion.future-tolerance`,
  inclusive): exactly `now + 5m` is accepted, `now + 5m + 1ms` is rejected.
- A rejected event does not stop the batch: the others are processed, and results come back **in input
  order**. The same id twice in one batch gives `ACCEPTED` then `DUPLICATE` (or `CONFLICT`).
- A missing field (`customerRef`, `meterCode`, `quantity`, `occurredAt`) fails the whole request with
  `400 validation_failed`; a batch outside 1..1,000 fails with `400 batch_size`.

## How idempotency works

```mermaid
sequenceDiagram
  autonumber
  participant S as Seller
  participant F as ApiKeyFilter
  participant C as EventsController
  participant I as IngestionService
  participant DB as PostgreSQL

  S->>F: POST /v1/events (X-Api-Key)
  F->>F: constant-time key check (401 invalid_api_key)
  F->>C: events[]
  C->>I: ingest(events) - one transaction per batch
  loop each event, in order
    I->>I: validate (id, quantity, future, meter, customer)
    I->>DB: INSERT ... ON CONFLICT (customer_id, event_id) DO NOTHING RETURNING id
    alt a row came back
      I-->>I: ACCEPTED
    else nothing inserted (key exists)
      I->>DB: UPDATE duplicate_count + 1 WHERE key AND payload_hash = hash
      I-->>I: 1 row = DUPLICATE, 0 rows = CONFLICT
    end
  end
  I-->>S: 200 {results: [...]}
```

`ON CONFLICT DO NOTHING` needs no application lock: when two transactions insert the same key, PostgreSQL
makes the second wait for the first, then inserts nothing. `ConcurrentIngestionTest` sends the same 500 events
from 8 threads at once and checks that exactly 500 rows exist and exactly 500 results are `ACCEPTED`.
A "check first, then insert" version of the same code fails that test with duplicate-key errors.

## Duplicate counter

Each stored event counts how many times it was sent again with the same payload (`duplicate_count`, V8).
The `UPDATE` that counts a repeat also tells `DUPLICATE` from `CONFLICT`: it matches only when the stored
`payload_hash` equals the new one, so one statement both decides and counts, and a `CONFLICT` changes
nothing. The event's own values never change. The row lock serializes concurrent repeats, so none is lost:
in `ConcurrentIngestionTest` (8 threads x the same 500 events), the 500 rows hold `sum(duplicate_count)` =
3,500 = 8 x 500 - 500. The event explorer shows the count as "Duplicate x2".

## Late and unbilled events

Events for a period that is already invoiced (**late**), and events with no subscription or no price at
`occurredAt` (**unbilled**), are accepted and stored like any other. Those flags are **derived when read** by
invoicing, reconciliation and the event explorer, not stored here
([ADR-6](decisions.md#adr-6-late-and-unbilled-are-derived-not-stored)).

## Configuration

| Property | Default | Meaning |
|---|---|---|
| `billing.ingestion.api-key` | `dev-ingestion-key` (env `INGESTION_API_KEY`) | the seller's key; startup fails if empty |
| `billing.ingestion.future-tolerance` | `PT5M` | how far ahead `occurredAt` may be |
