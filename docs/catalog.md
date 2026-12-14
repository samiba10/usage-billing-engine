# Catalog

The catalog holds **meters** (what is measured) and **plans** with immutable, numbered **versions** of
prices. A price change is a new version; a mistake in a version that is already in use is fixed by a
**correction** ([ADR-4](decisions.md#adr-4-price-change-new-version-correction-linked-version)).

## Meters

| Field | Example | Rule |
|---|---|---|
| `code` | `api_calls` | unique, lowercase `[a-z][a-z0-9_-]*` |
| `unit` | `call` | free text |
| `aggregation` | `SUM` | `SUM` (total in the segment) or `MAX` (peak, e.g. seats) |

## Prices

| Type | Meter | Uses | Charge |
|---|---|---|---|
| `FLAT` | none | `amountMicros` | fee per full period, billed in arrears, prorated by seconds |
| `PER_UNIT` | required | `amountMicros` | quantity x unit price |
| `TIERED` | required | `tiers` | graduated: each unit at its own tier |
| `VOLUME` | required | `tiers` | all units at the tier the total lands in |
| `PACKAGE` | required | `amountMicros`, `packageSize` | ceil(quantity / packageSize) x block price |

Example - the `pro` plan used in the tests: $49.00 a month plus API calls, the first 1,000 free.

| Tier `[from, to)` | Unit price (micros) | Per call |
|---|---|---|
| `[0, 1000)` | 0 | free |
| `[1000, 10000)` | 1,000 | $0.001 |
| `[10000, ∞)` | 500 | $0.0005 |

```json
{"effectiveFrom": "2026-12-01T00:00:00Z", "prices": [
  {"type": "FLAT", "amountMicros": 49000000},
  {"type": "TIERED", "meterCode": "api_calls", "tiers": [
    {"fromQty": 0,     "toQty": 1000,  "unitPriceMicros": 0},
    {"fromQty": 1000,  "toQty": 10000, "unitPriceMicros": 1000},
    {"fromQty": 10000, "toQty": null,  "unitPriceMicros": 500}]}]}
```

## Validation

A version is rejected with `400 invalid_plan` (the broken rule in `message`) unless:

- it has at least one price, and at most one `FLAT` price;
- every usage price names an existing meter, and each meter has at most one price in the version;
- `FLAT` has no meter, tiers or package size; `PER_UNIT` and `PACKAGE` have no tiers; `PACKAGE` has `packageSize > 0`;
- `TIERED` / `VOLUME` tiers start at 0, are sorted and contiguous (`toQty == next fromQty`), each `toQty > fromQty`, and only the last is unbounded (it must be);
- every amount and quantity is `>= 0`.

## Versions, locking and corrections

- `GET /v1/plans` lists every plan by code with its number of versions (corrections included).
  `GET /v1/segments?planVersionId=` shows which subscriptions a version bills, before it is corrected.
- `POST /v1/plans/{code}/versions` creates the next version number (1, 2, ...). Numbers are taken under a
  row lock on the plan, so concurrent requests never collide.
- A version is **locked** when a subscription starts using it (`CatalogApi.lock`, from the customers module).
- Versions are never updated or deleted: `PUT`, `PATCH` and `DELETE` on a version return `405`.
- `POST /v1/plans/{code}/versions/{n}/corrections` is allowed **only on a locked version**
  (`409 version_not_locked` otherwise) and only once per version (`409 version_already_corrected`; correct
  the correction instead). It creates the next version number with the **same `effectiveFrom`**, records
  `corrects = n`, and sets `n.correctedById`.
- `CatalogApi.effectiveForBilling(id)` follows `correctedById` to the last link: that is the version
  billing and re-rating use. The original stays as it was, for audit.
- `CatalogApi.versionEffectiveAt(plan, at)` = the newest uncorrected version with `effectiveFrom <= at`:
  what a subscription started (or changed) at `at` gets. A new subscription in a corrected version's time gets
  the correction directly.
- `CatalogApi.latest(plan)` = the newest version by `effectiveFrom` that has not been corrected (ties: the
  higher number). A correction of an old version therefore never shadows a later price change.
