---
name: billing-scenario-test
description: Write an integration test for a billing flow (subscribe, ingest, close, rerate, reconcile) with controlled time.
---

# Billing scenario test

## Setup
```java
@SpringBootTest
@Import(PostgresTestConfig.class)   // PostgreSQL 16 via Testcontainers (@ServiceConnection); never H2
class CloseAndFinalizeTest {
  @Autowired MutableClock clock;    // the Clock bean in tests; no Instant.now() anywhere
  @Autowired IngestionPort ingestion;
  ...
}
```

## Rules
- **Time**: start from a fixed UTC instant; move it with `clock.advance(Duration)`. Never sleep.
- **Fixtures**: use the fixture builders for the `pro` and `basic` plans (the plans from Tasks 3, 7 and 8),
  not hand-written inserts.
- **Usage goes in through `IngestionPort`**, never through SQL, so idempotency and validation are exercised.
- **Isolation**: each test creates its own customer refs (e.g. a random suffix), so tests do not see each
  other's data in the shared container.
- **Assertions**: exact cents (`assertEquals(11500, line.amountMinor())`) and exact document numbers
  (`INV-000001`). No ranges, no "greater than zero".
- **Boundaries**: periods and segments are half-open `[from, to)`; an event at `to` belongs to the next one.

## Concurrency pattern
```java
var pool = Executors.newFixedThreadPool(8);
var start = new CountDownLatch(1);
var futures = IntStream.range(0, 8)
    .mapToObj(i -> pool.submit(() -> { start.await(); return ingestion.ingest(batch); }))
    .toList();
start.countDown();                 // release all threads at once
for (var f : futures) f.get(30, TimeUnit.SECONDS);
// assert the event was counted exactly once
```
