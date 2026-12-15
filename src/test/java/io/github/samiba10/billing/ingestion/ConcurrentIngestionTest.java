package io.github.samiba10.billing.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.IngestionFixtures;
import io.github.samiba10.billing.support.PostgresTestConfig;
import io.github.samiba10.billing.support.TestClockConfig;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "billing.ingestion.api-key=" + IngestionFixtures.API_KEY)
@Import({PostgresTestConfig.class, TestClockConfig.class})
class ConcurrentIngestionTest {

  @LocalServerPort int port;
  @Autowired IngestionPort ingestion;
  @Autowired JdbcClient jdbc;

  @Test
  void eightThreadsSendingTheSame500EventsStoreEachOnce() throws Exception {
    var api = new Api(port);
    CatalogFixtures.ensureApiCallsMeter(api);
    String customer = IngestionFixtures.newCustomer(api);
    var occurredAt = TestClockConfig.START.minus(Duration.ofMinutes(30));
    List<EventInput> batch = IntStream.range(0, 500)
        .mapToObj(i -> new EventInput("evt-" + i, customer, "api_calls", i % 7, occurredAt))
        .toList();

    var pool = Executors.newFixedThreadPool(8);
    var start = new CountDownLatch(1);
    List<Future<List<IngestResult>>> futures = new ArrayList<>();
    for (int t = 0; t < 8; t++) {
      futures.add(pool.submit(() -> {
        start.await();
        return ingestion.ingest(batch);
      }));
    }
    start.countDown();

    long accepted = 0;
    for (var future : futures) {
      var results = future.get(60, TimeUnit.SECONDS);
      assertThat(results).hasSize(500);
      assertThat(results).allSatisfy(r ->
          assertThat(r.status()).isIn(EnumSet.of(IngestStatus.ACCEPTED, IngestStatus.DUPLICATE)));
      accepted += results.stream().filter(r -> r.status() == IngestStatus.ACCEPTED).count();
    }
    pool.shutdown();

    long rows = jdbc.sql("""
        select count(*) from usage_events e join customers c on c.id = e.customer_id where c.external_ref = :ref""")
        .param("ref", customer).query(Long.class).single();
    assertThat(rows).isEqualTo(500);
    assertThat(accepted).isEqualTo(500);
    // every other arrival was counted on its row: 8 x 500 - 500
    long duplicates = jdbc.sql("""
        select sum(duplicate_count) from usage_events e join customers c on c.id = e.customer_id
        where c.external_ref = :ref""")
        .param("ref", customer).query(Long.class).single();
    assertThat(duplicates).isEqualTo(3_500);
  }
}
