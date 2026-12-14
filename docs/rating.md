# Rating

`RatingEngine.rate(RatingInput)` turns a billing period, its segments (one plan version each) and the usage
totals of each segment into priced lines. It is a pure function: no database, no clock, no Spring beans.
Invoicing (Task 8) builds the input from `customers`, `catalog` and `usage`; re-rating feeds it the same
input with corrected prices.

```mermaid
flowchart LR
  period["period [from, to)"] --> input[RatingInput]
  segs["segments: plan version + [from, to) + usage by meter"] --> input
  input --> engine["RatingEngine.rate"]
  engine --> lines["RatedLine per (segment, price)"]
  input --> hash["InputsHash.of (sha256)"]
```

## Rules

- **Exact, then round once.** A usage line adds up micro-dollars exactly (`multiplyExact` / `addExact`) and
  converts to cents once, half away from zero. Two tiers of 5,000µ each make 10,000µ = **1 cent**, not 2.
- **Overflow throws.** A unit price of `Long.MAX_VALUE / 2` with quantity 3 raises `ArithmeticException`
  (HTTP 422 `amount_overflow`), never a wrapped number.
- **Tiers restart per segment** ([ADR-7](decisions.md#adr-7-tiers-restart-per-segment)).
- **Flat fees in arrears, prorated by seconds** ([ADR-8](decisions.md#adr-8-flat-fee-in-arrears-prorated-by-seconds)).
- Every price on the segment's plan version gives one line, even with no usage (amount 0). A meter with
  usage but **no price** on the plan gives **no line**; reconciliation reports it as unbilled.
- Lines are ordered by segment start, then price id, whatever order the segments came in.
- A segment must lie inside the period, `from < to`; negative usage is refused.

## Price types

The examples use the `pro` plan from the catalog page: FLAT $49 (49,000,000µ) and TIERED `api_calls` with
tiers `[0, 1000) @ 0µ`, `[1000, 10000) @ 1000µ`, `[10000, ∞) @ 500µ`. Every number below is asserted in
`RatingEngineTest`.

| Type | Rule | Example | Amount | `explanation` |
|---|---|---|---|---|
| `TIERED` | each unit at its tier's price, plus the flat fee of every tier reached | 15,000 calls | 0 + 9,000,000 + 2,500,000µ = **1150¢** | `0-999 x 1000 @ 0µ; 1000-9999 x 9000 @ 1000µ; 10000+ x 5000 @ 500µ` |
| `VOLUME` | every unit at the tier the total lands in, plus that tier's flat fee; 0 uses the first tier | 15,000 calls | 15,000 x 500µ = **750¢** | `15000 x 500µ (tier 10000+)` |
| `PACKAGE` | `ceil(q / size)` blocks x block price | 2,500 units, 1,000 per block @ 2,000,000µ | 3 x 2,000,000µ = **600¢** | `3 x 1000-unit package @ 2000000µ (2500 units)` |
| `PER_UNIT` | `q x price` | 12,345 x 400µ | 4,938,000µ = 493.8 -> **494¢** | `12345 x 400µ` |
| `FLAT` | `divRoundHalfAway(feeCents x segmentSeconds, periodSeconds)` | $49, 10 of 30 days | 4900 x 10/30 = **1633¢** | `4900¢ x 864000s / 2592000s` |

More asserted values:

- FLAT $49 for the full 30 days: **4900¢**; for 1 day: **163¢**; for 1 second: **0¢**.
- Tier flat fees: tiers `[0,100) @ 10µ + 1,000,000µ`, `[100,∞) @ 5µ + 2,000,000µ`. TIERED at 50 -> **100¢**;
  at 150 -> 3,001,250µ = **300¢**; at 0 -> **0¢** (no tier reached). VOLUME at 0 -> **100¢** (first tier's
  fee); at exactly 100 -> 2,000,500µ = **200¢**.

## Tiers restart per segment

A customer on `pro` who switches plan version mid-period has two segments. With 12,000 calls in each:

| | Segment 1 | Segment 2 | Total |
|---|---|---|---|
| Tiers restart (chosen) | 9,000 x 1000µ + 2,000 x 500µ = **1000¢** | **1000¢** | **2000¢** |
| One 24,000-call line | | | 1600¢ |

## Inputs hash

`InputsHash.of(input)` is the sha256 (64 hex chars) of a canonical string: the period, then each segment by
start with its id, plan version (id, code, number), range and usage sorted by meter code. Plan versions are
immutable, so the version id stands for its prices. Equal inputs give the same hash in any segment or map
order; changing any quantity by one changes it. Invoicing stores it so re-rating can tell whether anything
changed.

## Properties (jqwik, 1,000 tries each)

`RatingPropertiesTest` checks, over random tiers, prices and quantities:

- TIERED amount never decreases when quantity grows.
- A single-tier TIERED, a single-tier VOLUME and a PER_UNIT price agree for any quantity.
- FLAT over N contiguous segments covering the period sums to the full fee within N - 1 cents.
- `rate` gives equal lists for the same input, and for the same segments in reverse order.
- `InputsHash` is equal for equal inputs and differs when any quantity changes.
