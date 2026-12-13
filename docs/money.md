# Money

All arithmetic on money is exact integer arithmetic in `shared/Money.java`
([ADR-2](decisions.md#adr-2-integer-money-unit-prices-in-micro-dollars)).

## Units

| What | Type | Unit | Name suffix | Example |
|---|---|---|---|---|
| Amount (invoice line, total) | `long` / `BIGINT` | cents (minor units) | `...Minor` | `1150` = $11.50 |
| Unit price | `long` / `BIGINT` | micro-dollars | `...Micros` | `400` = $0.0004 per API call |
| Quantity | `long` / `BIGINT` | the meter's base unit, `>= 0` | - | `25000` API calls |

1 USD = 1,000,000 micros, so 1 cent = `Money.MICROS_PER_MINOR` = 10,000 micros.
No `float`, `double` or `BigDecimal` anywhere in money or quantity code.

## Rounding

A line total is computed exactly in micros (quantity x unit price) and rounded **once**, to cents,
**half away from zero** (`Money.microsToMinor`). Intermediate values are never rounded.

| Micros | Cents | Why |
|---|---|---|
| 5,000 | 1 | exactly half a cent rounds away from zero |
| 4,999 | 0 | below half |
| 15,000 | 2 | 1.5 cents -> 2 |
| -5,000 | -1 | away from zero for credits too |
| 11,500,000 | 1150 | $11.50 |

`Money.divRoundHalfAway(numerator, denominator)` uses the same rule for proration. For example a $49.00
fee (4,900 cents) for 10 of 30 days: `4900 x 10 / 30` = 1,633.33 -> **1633** cents; `4901 x 10 / 30` =
1,633.67 -> **1634**. The rounding step cannot overflow, even for denominators close to `Long.MAX_VALUE`.

## Overflow

`Money.mul` is `Math.multiplyExact`: a product too large for a `long` throws `ArithmeticException`, which
the API returns as `422 amount_overflow`. A result never wraps to a wrong number.
