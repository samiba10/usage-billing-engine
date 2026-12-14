package io.github.samiba10.billing.invoicing;

import static io.github.samiba10.billing.support.InvoicingFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.samiba10.billing.ingestion.EventInput;
import io.github.samiba10.billing.ingestion.IngestStatus;
import io.github.samiba10.billing.ingestion.IngestionPort;
import io.github.samiba10.billing.shared.DomainException;
import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.IngestionFixtures;
import io.github.samiba10.billing.support.MutableClock;
import io.github.samiba10.billing.support.PostgresTestConfig;
import io.github.samiba10.billing.support.TestClockConfig;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Period close and finalization. Its own application context (the extra property), so its own database:
 * the first scenario sees an empty document sequence and can assert {@code INV-000001} and exact
 * {@code closeDue} counts. Later scenarios finalize their own period by id and never call {@code closeDue}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"billing.ingestion.api-key=" + IngestionFixtures.API_KEY, "spring.application.name=finalizer-test"})
@Import({PostgresTestConfig.class, TestClockConfig.class})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FinalizerTest {

  private static final String JAN_1 = "2027-01-01T00:00:00Z";

  @LocalServerPort int port;
  @Autowired InvoicingApi invoicing;
  @Autowired IngestionPort ingestion;
  @Autowired MutableClock clock;
  @Autowired JdbcClient jdbc;

  private Api api;

  @BeforeEach
  void setUp() {
    api = new Api(port);
    clock.set(TestClockConfig.START);
  }

  private void ingest(String customerRef, long quantity, String occurredAt) {
    clock.set(max(clock.instant(), Instant.parse(occurredAt)));
    var result = ingestion.ingest(List.of(
        new EventInput(UUID.randomUUID().toString(), customerRef, "api_calls", quantity, Instant.parse(occurredAt))));
    assertThat(result.get(0).status()).isEqualTo(IngestStatus.ACCEPTED);
  }

  private static Instant max(Instant a, Instant b) {
    return a.isAfter(b) ? a : b;
  }

  private PeriodRef open(long subscriptionId) {
    return invoicing.openPeriod(subscriptionId).orElseThrow();
  }

  private static List<Long> amounts(InvoiceView invoice) {
    return invoice.lines().stream().map(InvoiceLineView::amountMinor).toList();
  }

  @Test
  @Order(1)
  void januaryClosesAfterGraceAsTheFirstInvoice() {
    var customer = newCustomer(api);
    String pro = newPlan(api, "pro", CatalogFixtures.PRO_PRICES);
    long sub = subscribe(api, customer.id(), pro, JAN_1);
    ingest(customer.ref(), 15_000, "2027-01-20T10:00:00Z");
    var january = open(sub);
    // a second customer whose rating overflows: its period must stay OPEN without holding back the first
    var broken = newCustomer(api);
    String huge = newPlan(api, "huge", """
        [{"type": "PER_UNIT", "meterCode": "api_calls", "amountMicros": %d}]""".formatted(Long.MAX_VALUE / 2));
    long brokenSub = subscribe(api, broken.id(), huge, JAN_1);
    ingest(broken.ref(), 3, "2027-01-20T10:00:00Z");
    assertThat(january.from()).isEqualTo(JAN_1);
    assertThat(january.to()).isEqualTo("2027-02-01T00:00:00Z");

    // grace (PT24H) not elapsed: nothing closes, and a manual finalize is refused
    clock.set(Instant.parse("2027-02-01T23:59:59Z"));
    assertEquals(0, invoicing.closeDue(clock.instant()));
    var early = api.post("admin", "/v1/periods/" + january.id() + "/finalize", null);
    assertThat(early.status()).isEqualTo(409);
    assertThat(early.code()).isEqualTo("grace_not_elapsed");

    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    assertEquals(1, invoicing.closeDue(clock.instant()));
    assertThat(open(brokenSub).state()).isEqualTo(PeriodState.OPEN);

    var docs = invoicing.documentsForPeriod(january.id());
    assertThat(docs).hasSize(1);
    var invoice = docs.get(0);
    assertEquals("INV-000001", invoice.number());
    assertEquals(DocumentType.INVOICE, invoice.type());
    assertEquals(6050, invoice.totalMinor()); // FLAT 4900 + TIERED 1150
    assertEquals(List.of(4900L, 1150L), amounts(invoice));
    assertEquals("4900¢ x 2678400s / 2678400s", invoice.lines().get(0).explanation());
    assertEquals("0-999 x 1000 @ 0µ; 1000-9999 x 9000 @ 1000µ; 10000+ x 5000 @ 500µ",
        invoice.lines().get(1).explanation());
    assertThat(invoice.finalizedAt()).isEqualTo("2027-02-02T00:00:00Z");
    assertThat(invoice.inputsHash()).hasSize(64);

    var february = open(sub);
    assertThat(february.from()).isEqualTo("2027-02-01T00:00:00Z");
    assertThat(february.to()).isEqualTo("2027-03-01T00:00:00Z");
    assertThat(february.state()).isEqualTo(PeriodState.OPEN);
    assertThat(invoicing.invoicedPeriodIds()).contains(january.id());
    assertEquals(0, invoicing.closeDue(clock.instant())); // February is not due yet; the broken period fails again

    // the failed finalization took no number: the next invoice is INV-000002
    var other = newCustomer(api);
    long otherSub = subscribe(api, other.id(), pro, JAN_1);
    assertEquals("INV-000002", invoicing.finalizePeriod(open(otherSub).id()).number());
  }

  @Test
  void midCycleChangeBillsTwoSegmentsEachOnItsOwnPlan() {
    var customer = newCustomer(api);
    String pro = newPlan(api, "pro", CatalogFixtures.PRO_PRICES);
    String basic = newPlan(api, "basic", BASIC_PRICES);
    long sub = subscribe(api, customer.id(), pro, JAN_1);
    ingest(customer.ref(), 6_000, "2027-01-05T00:00:00Z");
    changePlan(api, sub, basic, "2027-01-11T00:00:00Z");
    ingest(customer.ref(), 3_000, "2027-01-20T00:00:00Z");

    var period = open(sub);
    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    var invoice = invoicing.finalizePeriod(period.id());

    // segment 1 (pro, 10 of 31 days): FLAT 4900 x 10/31 = 1580.6 -> 1581; TIERED 6,000 -> 5,000 x 1000µ = 500
    // segment 2 (basic, 21 of 31 days): FLAT 1900 x 21/31 = 1287.1 -> 1287; TIERED 3,000 -> 2,500 x 2000µ = 500
    assertEquals(List.of(1581L, 500L, 1287L, 500L), amounts(invoice));
    assertEquals(3868, invoice.totalMinor());
    assertEquals("4900¢ x 864000s / 2678400s", invoice.lines().get(0).explanation());
    assertEquals("1900¢ x 1814400s / 2678400s", invoice.lines().get(2).explanation());
    assertThat(invoice.lines().get(0).segmentId()).isNotEqualTo(invoice.lines().get(2).segmentId());
  }

  @Test
  void anEventAtExactlyTheBoundaryBelongsToTheNextPeriod() {
    var customer = newCustomer(api);
    String pro = newPlan(api, "pro", CatalogFixtures.PRO_PRICES);
    long sub = subscribe(api, customer.id(), pro, JAN_1);
    ingest(customer.ref(), 2_000, "2027-01-31T23:59:59Z");
    ingest(customer.ref(), 20_000, "2027-02-01T00:00:00Z");

    var january = open(sub);
    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    var invoice = invoicing.finalizePeriod(january.id());
    assertThat(invoice.lines().get(1).quantity()).isEqualTo(2_000);
    assertEquals(5000, invoice.totalMinor()); // 4900 + 1,000 x 1000µ = 100

    var february = invoicing.upcoming(customer.id());
    assertThat(february.periodFrom()).isEqualTo("2027-02-01T00:00:00Z");
    assertThat(february.lines().get(1).quantity()).isEqualTo(20_000);
    assertEquals(6300, february.totalMinor()); // 4900 + 9,000 x 1000µ + 10,000 x 500µ = 1400
  }

  @Test
  void aCorrectionMadeBeforeTheCloseIsWhatGetsInvoiced() {
    var customer = newCustomer(api);
    String pro = newPlan(api, "pro", CatalogFixtures.PRO_PRICES);
    long sub = subscribe(api, customer.id(), pro, JAN_1); // locks pro v1
    ingest(customer.ref(), 15_000, "2027-01-20T10:00:00Z");
    var r = api.post("admin", "/v1/plans/" + pro + "/versions/1/corrections",
        "{\"prices\": " + CatalogFixtures.PRO_PRICES.replace("\"unitPriceMicros\": 500", "\"unitPriceMicros\": 400") + "}");
    assertThat(r.status()).as(r.raw()).isEqualTo(201);

    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    var invoice = invoicing.finalizePeriod(open(sub).id());
    // tier 3 at 400µ: 9,000 x 1000µ + 5,000 x 400µ = 11,000,000µ = 1100 (v1 would give 1150)
    assertEquals(List.of(4900L, 1100L), amounts(invoice));
  }

  @Test
  void finalizeIsIdempotent() {
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), JAN_1);
    var period = open(sub);
    clock.set(Instant.parse("2027-02-05T00:00:00Z"));
    var first = invoicing.finalizePeriod(period.id());
    var second = invoicing.finalizePeriod(period.id());
    assertThat(second).isEqualTo(first);
    var viaRest = api.post("admin", "/v1/periods/" + period.id() + "/finalize", null);
    assertThat(viaRest.status()).isEqualTo(200);
    assertThat(viaRest.json().path("number").asString()).isEqualTo(first.number());
    assertThat(invoicing.documentsForPeriod(period.id())).hasSize(1);
  }

  @Test
  void cancellationEndsThePeriodAndPaysOnlyTheShareUsed() {
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), JAN_1);
    cancel(api, sub, "2027-01-21T00:00:00Z");

    var period = open(sub);
    assertThat(period.to()).isEqualTo("2027-01-21T00:00:00Z");
    clock.set(Instant.parse("2027-01-22T00:00:00Z")); // the clipped period's end + grace
    var invoice = invoicing.finalizePeriod(period.id());
    // the fee is prorated over the full anniversary period, not the clipped one: 4900 x 20/31 = 3161.3 -> 3161
    assertEquals(List.of(3161L, 0L), amounts(invoice));
    assertEquals("4900¢ x 1728000s / 2678400s", invoice.lines().get(0).explanation());
    assertThat(invoicing.openPeriod(sub)).isEmpty(); // cancelled: no next period
  }

  @Test
  void cancellationAtTheStartOfTheOpenPeriodLeavesNothingToBill() {
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), JAN_1);
    var january = open(sub);
    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    invoicing.finalizePeriod(january.id());
    cancel(api, sub, "2027-02-01T00:00:00Z");
    assertThat(invoicing.openPeriod(sub)).isEmpty();
  }

  @Test
  void unknownPeriodIs404() {
    var r = api.post("admin", "/v1/periods/999999999/finalize", null);
    assertThat(r.status()).isEqualTo(404);
    assertThat(r.code()).isEqualTo("period_not_found");
    assertThatThrownBy(() -> invoicing.documentsForPeriod(999_999_999))
        .isInstanceOf(DomainException.class);
  }

  @Test
  void viewerCannotFinalize() {
    assertThat(api.post("viewer", "/v1/periods/1/finalize", null).status()).isEqualTo(403);
  }

  @Test
  void finalizedDocumentsCannotBeChanged() {
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), JAN_1);
    var period = open(sub);
    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    var invoice = invoicing.finalizePeriod(period.id());

    assertThatThrownBy(() -> jdbc.sql("update documents set total_minor = 0 where id = :id")
        .param("id", invoice.id()).update())
        .isInstanceOf(DataAccessException.class).hasMessageContaining("immutable");
    assertThatThrownBy(() -> jdbc.sql("delete from document_lines where document_id = :id")
        .param("id", invoice.id()).update())
        .isInstanceOf(DataAccessException.class).hasMessageContaining("immutable");
  }
}
