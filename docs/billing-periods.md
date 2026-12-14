# Customers, subscriptions and billing periods

A **customer** (identified by the seller's `externalRef`) has at most one running **subscription**. A
subscription is a chain of **segments**: each segment is `[from, to)` on one plan version. A plan change
closes the open segment and opens the next one at the same instant; a cancellation closes the last one.

## Anniversary billing in UTC

Periods follow the subscription's start, not the calendar month
([ADR-5](decisions.md#adr-5-anniversary-billing-in-utc)):

- The **anchor day** is the start's day of month in UTC; every period boundary keeps the start's time of day.
- A period ends on the anchor day of the next month. If that month is shorter, the day **clamps** to its
  last day - and goes back to the anchor day as soon as the month allows it.
- Periods are half-open `[from, to)`: an event at exactly `to` belongs to the next period.

| Period starts | Anchor | Period ends | Why |
|---|---|---|---|
| 2027-01-15 00:00 | 15 | 2027-02-15 00:00 | plain month |
| 2027-01-31 10:00 | 31 | 2027-02-28 10:00 | February has 28 days: clamp |
| 2027-02-28 10:00 | 31 | 2027-03-31 10:00 | back to the anchor |
| 2028-01-31 10:00 | 31 | 2028-02-29 10:00 | leap year |
| 2027-01-30 08:30 | 30 | 2027-02-28 08:30 | clamp, then 2027-03-30 |
| 2026-12-31 23:59:59 | 31 | 2027-01-31 23:59:59 | year rollover |

`BillingCalendar.periodStarting(start, anchorDay)` returns the period that begins at `start`; the next one
begins at its `to`.

## Lifecycle rules

| Action | Rule | Error |
|---|---|---|
| Subscribe | the plan version **in force at the start** is used (`CatalogApi.versionEffectiveAt`) and locked | 422 `no_version_in_effect` |
| Subscribe | no other subscription of the customer is running at the start (not cancelled, or cancelled later) | 409 `subscription_exists` |
| Plan change at `T` | `T` is after the current segment starts | 422 `invalid_change_time` |
| Plan change at `T` | `T` is not before the start of the open (not yet invoiced) period | 422 `change_in_closed_period` |
| Plan change | the new version differs from the current one | 422 `same_plan_version` |
| Plan change / cancel | the subscription is not cancelled | 409 `subscription_cancelled` |
| Cancel at `T` | same time rules as a plan change; the last segment ends at `T` | as above |

The open period start comes from `OpenPeriodLookup`, an interface owned by `customers` and implemented by
`invoicing` (Task 8), so the modules do not depend on each other in a cycle. Until `invoicing` exists, no
implementation is registered and only the segment rule applies.

A new plan version does not move existing subscribers by itself: they stay on their version until a plan
change. Corrections are different - billing always follows a version's correction chain.

## Events

Published in the same transaction as the change: `SubscriptionStarted(subscriptionId, customerId,
startedAt, anchorDay)`, `PlanChanged(subscriptionId, oldSegmentId, newSegmentId, at)`,
`SubscriptionCancelled(subscriptionId, at)`. `invoicing` listens to open and close periods.

## Database guarantees

- `customers.external_ref` is unique.
- A partial unique index allows one subscription without `cancelled_at` per customer; a row lock on the
  customer serializes concurrent subscribe calls.
- A partial unique index allows one open segment (`to_at is null`) per subscription; `to_at > from_at`.
