package io.github.samiba10.billing;

import static io.github.samiba10.billing.support.InvoicingFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.samiba10.billing.ingestion.EventInput;
import io.github.samiba10.billing.ingestion.IngestResult;
import io.github.samiba10.billing.ingestion.IngestStatus;
import io.github.samiba10.billing.ingestion.IngestionPort;
import io.github.samiba10.billing.invoicing.InvoiceView;
import io.github.samiba10.billing.invoicing.InvoicingApi;
import io.github.samiba10.billing.reconciliation.ReconStatus;
import io.github.samiba10.billing.reconciliation.ReconciliationApi;
import io.github.samiba10.billing.reconciliation.ReconciliationRow;
import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.IngestionFixtures;
import io.github.samiba10.billing.support.MutableClock;
import io.github.samiba10.billing.support.PostgresTestConfig;
import io.github.samiba10.billing.support.TestClockConfig;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Two months of a small business, end to end, on its own database: three customers - A stays on `pro`, B moves
 * to `basic` mid-January, C cancels on 10 February - with duplicate and late events. Everything goes through
 * the public module APIs and REST, the way the jobs and the seller would.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"billing.ingestion.api-key=" + IngestionFixtures.API_KEY, "spring.application.name=end-to-end-test"})
@Import({PostgresTestConfig.class, TestClockConfig.class})
class EndToEndBillingTest {

  @LocalServerPort int port;
  @Autowired IngestionPort ingestion;
  @Autowired InvoicingApi invoicing;
  @Autowired ReconciliationApi reconciliation;
  @Autowired MutableClock clock;
  @Autowired JdbcClient jdbc;

  private static EventInput event(String id, Customer c, long quantity, String occurredAt) {
    return new EventInput(id, c.ref(), "api_calls", quantity, Instant.parse(occurredAt));
  }

  private List<IngestStatus> send(EventInput... events) {
    return ingestion.ingest(List.of(events)).stream().map(IngestResult::status).toList();
  }

  @Test
  void twoMonthsOfThreeCustomersReconcileAndNumberGaplessly() {
    var api = new Api(port);
    String pro = newPlan(api, "pro", CatalogFixtures.PRO_PRICES);
    String basic = newPlan(api, "basic", BASIC_PRICES);
    var a = newCustomer(api);
    var b = newCustomer(api);
    var c = newCustomer(api);
    long subA = subscribe(api, a.id(), pro, "2027-01-01T00:00:00Z");
    long subB = subscribe(api, b.id(), pro, "2027-01-01T00:00:00Z");
    long subC = subscribe(api, c.id(), pro, "2027-01-01T00:00:00Z");
    changePlan(api, subB, basic, "2027-01-16T00:00:00Z");

    // January usage, sent on 31 Jan; the seller retries one event (a duplicate)
    clock.set(Instant.parse("2027-01-31T12:00:00Z"));
    assertThat(send(
        event("a-1", a, 10_000, "2027-01-05T00:00:00Z"),
        event("a-2", a, 5_000, "2027-01-25T00:00:00Z"),
        event("b-1", b, 6_000, "2027-01-10T00:00:00Z"),
        event("b-2", b, 3_000, "2027-01-20T00:00:00Z"),
        event("c-1", c, 2_000, "2027-01-15T00:00:00Z")))
        .containsOnly(IngestStatus.ACCEPTED);
    assertThat(send(event("a-1", a, 10_000, "2027-01-05T00:00:00Z"))).containsExactly(IngestStatus.DUPLICATE);

    // January closes after the grace window
    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    assertEquals(3, invoicing.closeDue(clock.instant()));

    // a late January event for A arrives on 3 Feb; C cancels on 10 Feb; February usage, incl. C after cancelling
    clock.set(Instant.parse("2027-02-03T00:00:00Z"));
    assertThat(send(event("a-late", a, 1_000, "2027-01-30T00:00:00Z"))).containsExactly(IngestStatus.ACCEPTED);
    cancel(api, subC, "2027-02-10T00:00:00Z");
    clock.set(Instant.parse("2027-02-27T00:00:00Z"));
    assertThat(send(
        event("a-3", a, 20_000, "2027-02-14T00:00:00Z"),
        event("b-3", b, 1_000, "2027-02-14T00:00:00Z"),
        event("c-2", c, 800, "2027-02-05T00:00:00Z"),
        event("c-3", c, 400, "2027-02-20T00:00:00Z")))
        .containsOnly(IngestStatus.ACCEPTED);

    // February closes (C's period ended on 10 Feb); then the nightly re-rating picks up A's late event
    clock.set(Instant.parse("2027-03-02T00:00:00Z"));
    assertEquals(3, invoicing.closeDue(clock.instant()));
    var needing = invoicing.periodsNeedingRerate();
    assertThat(needing).hasSize(1);
    needing.forEach(invoicing::rerate);

    // reconciliation: nothing billed differs from usage; C's 400 calls after cancelling are reported unbilled
    var rows = reconciliation.runAll();
    assertThat(rows).extracting(ReconciliationRow::status).doesNotContain(ReconStatus.MISMATCH);
    assertThat(rows).filteredOn(r -> r.status() == ReconStatus.UNBILLED).containsExactly(
        new ReconciliationRow(rows.stream().filter(r -> r.customerId() == c.id() && r.status() == ReconStatus.UNBILLED)
            .findFirst().orElseThrow().periodId(), c.id(), "api_calls", 400, 0, 400, ReconStatus.UNBILLED));
    assertThat(rows).filteredOn(r -> r.customerId() == a.id()).extracting(ReconciliationRow::rawQuantity)
        .containsExactly(16_000L, 20_000L);

    // 6 invoices + 1 adjustment, numbered INV-000001..INV-000007 with no gap
    var numbers = jdbc.sql("select number from documents order by number").query(String.class).list();
    assertThat(numbers).isEqualTo(IntStream.rangeClosed(1, 7).mapToObj("INV-%06d"::formatted).toList());

    // what A was billed for January in total = what January costs: 4900 + 1150 + 50 (late 1,000 x 500µ)
    long januaryA = invoicing.invoicedPeriodIds().stream()
        .flatMap(p -> invoicing.documentsForPeriod(p).stream())
        .filter(d -> d.customerId() == a.id() && d.periodFrom().equals(Instant.parse("2027-01-01T00:00:00Z")))
        .mapToLong(InvoiceView::totalMinor).sum();
    assertEquals(6100, januaryA);
    assertThat(invoicing.openPeriod(subC)).isEmpty();
    assertThat(invoicing.openPeriod(subA)).isPresent();
  }
}
