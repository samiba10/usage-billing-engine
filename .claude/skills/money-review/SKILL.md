---
name: money-review
description: Review any change that touches amounts, prices, quantities or rounding before it is committed.
---

# Money review

Run this checklist on every change to amounts, prices, quantities or rounding. Fix anything that fails
before committing.

- [ ] **No floating point or BigDecimal in money or quantity paths.**
  ```bash
  grep -rnE '\b(float|double|Float|Double|BigDecimal)\b' src/main/java
  ```
  Every hit must be outside money and quantity code, or removed.
- [ ] **Units in names.** Amounts in cents end in `...Minor`, unit prices in micro-dollars end in `...Micros`
  (1 USD = 1,000,000 micros; 1 cent = 10,000 micros). Quantities are `long`, in the meter's base unit, `>= 0`.
- [ ] **Exact arithmetic.** Multiplication and addition of money go through `Math.multiplyExact` /
  `Math.addExact` (or `Money.mul`). Overflow throws, never wraps.
- [ ] **Round once per line.** Line totals are computed exactly in micros and rounded to cents once, through
  `Money.microsToMinor` (half away from zero). No rounding of intermediate values.
- [ ] **Overflow maps to 422.** `ArithmeticException` -> HTTP 422 `amount_overflow` (in
  `GlobalExceptionHandler`), never 500 and never a wrapped number.
- [ ] **Worked example test.** A test with exact cents for the new behavior, added to `RatingEngineTest`
  or the feature's test.
- [ ] **Finalized documents never change.** Corrections are `ADJUSTMENT` documents.
  ```bash
  grep -rniE 'update\s+documents' src/main
  ```
  Any hit must not touch a finalized document.
