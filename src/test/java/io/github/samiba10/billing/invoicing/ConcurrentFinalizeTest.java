package io.github.samiba10.billing.invoicing;

import static io.github.samiba10.billing.support.InvoicingFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.MutableClock;
import io.github.samiba10.billing.support.PostgresTestConfig;
import io.github.samiba10.billing.support.TestClockConfig;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Its own context and database, so the document sequence starts at 1 for the first test. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "spring.application.name=concurrent-finalize-test")
@Import({PostgresTestConfig.class, TestClockConfig.class})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ConcurrentFinalizeTest {

  @LocalServerPort int port;
  @Autowired InvoicingApi invoicing;
  @Autowired MutableClock clock;
  @Autowired JdbcClient jdbc;

  private List<Long> openPeriods(int n) {
    var api = new Api(port);
    String pro = newPlan(api, "pro", CatalogFixtures.PRO_PRICES);
    var ids = new ArrayList<Long>();
    for (int i = 0; i < n; i++) {
      long sub = subscribe(api, newCustomer(api).id(), pro, "2027-01-01T00:00:00Z");
      ids.add(invoicing.openPeriod(sub).orElseThrow().id());
    }
    clock.set(Instant.parse("2027-02-03T00:00:00Z"));
    return ids;
  }

  private static <T> List<T> runTogether(List<Callable<T>> tasks) throws Exception {
    var pool = Executors.newFixedThreadPool(tasks.size());
    try {
      var start = new CountDownLatch(1);
      List<Future<T>> futures = tasks.stream().map(t -> pool.submit(() -> {
        start.await();
        return t.call();
      })).toList();
      start.countDown();
      var results = new ArrayList<T>();
      for (var f : futures) {
        results.add(f.get(60, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  @Order(1)
  void twentyPeriodsFromFourThreadsGetGaplessNumbers() throws Exception {
    var periods = openPeriods(20);
    List<Callable<List<String>>> workers = IntStream.range(0, 4).<Callable<List<String>>>mapToObj(w -> () -> {
      var numbers = new ArrayList<String>();
      for (int i = w; i < periods.size(); i += 4) {
        numbers.add(invoicing.finalizePeriod(periods.get(i)).number());
      }
      return numbers;
    }).toList();

    var numbers = runTogether(workers).stream().flatMap(List::stream).sorted().toList();
    var expected = IntStream.rangeClosed(1, 20).mapToObj(i -> "INV-%06d".formatted(i)).toList();
    assertThat(numbers).isEqualTo(expected);
  }

  @Test
  @Order(2)
  void samePeriodFinalizedTwiceAtOnceGivesOneInvoice() throws Exception {
    long period = openPeriods(1).get(0);
    List<Callable<InvoiceView>> twice = List.of(
        () -> invoicing.finalizePeriod(period), () -> invoicing.finalizePeriod(period));
    var results = runTogether(twice);
    assertThat(results.get(0)).isEqualTo(results.get(1));
    long rows = jdbc.sql("select count(*) from documents where period_id = :p").param("p", period)
        .query(Long.class).single();
    assertThat(rows).isEqualTo(1);
    assertThat(results.get(0).number()).isEqualTo("INV-000021");
  }
}
