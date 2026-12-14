package io.github.samiba10.billing.invoicing;

import static io.github.samiba10.billing.support.InvoicingFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.samiba10.billing.ingestion.EventInput;
import io.github.samiba10.billing.ingestion.IngestStatus;
import io.github.samiba10.billing.ingestion.IngestionPort;
import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.IngestionFixtures;
import io.github.samiba10.billing.support.MutableClock;
import io.github.samiba10.billing.support.PostgresTestConfig;
import io.github.samiba10.billing.support.TestClockConfig;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/**
 * Re-rating, continuing the Task 8 scenario: January invoiced as INV-000001, total 6050. Its own context and
 * database, so document numbers are exact. The first test is the whole story, in order.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"billing.ingestion.api-key=" + IngestionFixtures.API_KEY, "spring.application.name=rerate-test"})
@Import({PostgresTestConfig.class, TestClockConfig.class})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RerateTest {

  private static final String JAN_1 = "2027-01-01T00:00:00Z";

  @LocalServerPort int port;
  @Autowired InvoicingApi invoicing;
  @Autowired IngestionPort ingestion;
  @Autowired MutableClock clock;

  private void ingest(String customerRef, long quantity, String occurredAt) {
    var result = ingestion.ingest(List.of(
        new EventInput(UUID.randomUUID().toString(), customerRef, "api_calls", quantity, Instant.parse(occurredAt))));
    assertThat(result.get(0).status()).isEqualTo(IngestStatus.ACCEPTED);
  }

  @Test
  @Order(1)
  void lateUsageThenACorrectionEachGetAnAdjustmentAndNothingNewGetsNone() {
    var api = new Api(port);
    var customer = newCustomer(api);
    String pro = newPlan(api, "pro", CatalogFixtures.PRO_PRICES);
    long sub = subscribe(api, customer.id(), pro, JAN_1);
    clock.set(Instant.parse("2027-01-25T00:00:00Z"));
    ingest(customer.ref(), 15_000, "2027-01-20T10:00:00Z");

    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    long january = invoicing.openPeriod(sub).orElseThrow().id();
    assertEquals(1, invoicing.closeDue(clock.instant()));
    var invoice = invoicing.documentsForPeriod(january).get(0);
    assertEquals("INV-000001", invoice.number());
    assertEquals(6050, invoice.totalMinor());
    assertThat(invoicing.periodsNeedingRerate()).doesNotContain(january);

    // 1,000 late api_calls: occurred 20 Jan, received 5 Feb (after the grace window)
    clock.set(Instant.parse("2027-02-05T00:00:00Z"));
    ingest(customer.ref(), 1_000, "2027-01-20T12:00:00Z");
    assertThat(invoicing.periodsNeedingRerate()).containsExactly(january);

    var late = invoicing.rerate(january).orElseThrow();
    assertEquals("INV-000002", late.number());
    assertEquals(DocumentType.ADJUSTMENT, late.type());
    assertThat(late.lines()).hasSize(1);
    var lateLine = late.lines().get(0);
    assertEquals("api_calls", lateLine.meterCode());
    assertEquals(1_000, lateLine.quantity());
    assertEquals(50, lateLine.amountMinor()); // 1,000 x 500µ
    assertEquals(50, late.totalMinor());
    assertEquals("billed 15000 units / 1150¢, now 16000 units / 1200¢: "
        + "0-999 x 1000 @ 0µ; 1000-9999 x 9000 @ 1000µ; 10000+ x 6000 @ 500µ", lateLine.explanation());
    assertEquals(invoice, invoicing.documentsForPeriod(january).get(0)); // the invoice is untouched
    assertThat(invoicing.periodsNeedingRerate()).doesNotContain(january);

    // a correction of pro v1: tier 3 from 500µ to 400µ
    var r = api.post("admin", "/v1/plans/" + pro + "/versions/1/corrections",
        "{\"prices\": " + CatalogFixtures.PRO_PRICES.replace("\"unitPriceMicros\": 500", "\"unitPriceMicros\": 400") + "}");
    assertThat(r.status()).as(r.raw()).isEqualTo(201);
    assertThat(invoicing.periodsNeedingRerate()).containsExactly(january);

    var credit = invoicing.rerate(january).orElseThrow();
    assertEquals("INV-000003", credit.number());
    assertThat(credit.lines()).hasSize(1); // the FLAT fee did not change
    var creditLine = credit.lines().get(0);
    assertEquals(0, creditLine.quantity());
    assertEquals(-60, creditLine.amountMinor()); // 16,000 calls: 6,000 tier-3 units x -100µ = -600,000µ
    assertEquals(-60, credit.totalMinor());
    assertEquals("billed 16000 units / 1200¢, now 16000 units / 1140¢: "
        + "0-999 x 1000 @ 0µ; 1000-9999 x 9000 @ 1000µ; 10000+ x 6000 @ 400µ", creditLine.explanation());
    assertThat(invoicing.periodsNeedingRerate()).doesNotContain(january);

    // nothing new: no document, and no number taken
    assertThat(invoicing.rerate(january)).isEmpty();
    assertThat(invoicing.documentsForPeriod(january)).extracting(InvoiceView::number)
        .containsExactly("INV-000001", "INV-000002", "INV-000003");
    assertEquals(6050 + 50 - 60, invoicing.documentsForPeriod(january).stream().mapToLong(InvoiceView::totalMinor).sum());

    clock.set(Instant.parse("2027-03-02T00:00:00Z"));
    long february = invoicing.openPeriod(sub).orElseThrow().id();
    assertEquals("INV-000004", invoicing.finalizePeriod(february).number());
  }

  @Test
  void aPriceDroppedByACorrectionIsCreditedInFull() {
    var api = new Api(port);
    var customer = newCustomer(api);
    String pro = newPlan(api, "pro", CatalogFixtures.PRO_PRICES);
    long sub = subscribe(api, customer.id(), pro, JAN_1);
    clock.set(Instant.parse("2027-01-25T00:00:00Z"));
    ingest(customer.ref(), 15_000, "2027-01-20T10:00:00Z");
    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    long period = invoicing.openPeriod(sub).orElseThrow().id();
    var invoice = invoicing.finalizePeriod(period);
    long tieredPriceId = invoice.lines().get(1).priceId();

    var r = api.post("admin", "/v1/plans/" + pro + "/versions/1/corrections",
        "{\"prices\": [{\"type\": \"FLAT\", \"amountMicros\": 49000000}]}");
    assertThat(r.status()).as(r.raw()).isEqualTo(201);

    var credit = invoicing.rerate(period).orElseThrow();
    assertThat(credit.lines()).hasSize(1);
    var line = credit.lines().get(0);
    assertEquals(tieredPriceId, line.priceId());
    assertEquals(-15_000, line.quantity());
    assertEquals(-1150, line.amountMinor());
    assertEquals("billed 15000 units / 1150¢, now 0 units / 0¢", line.explanation());
  }

  @Test
  void restEndpoints() {
    var api = new Api(port);
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), JAN_1);
    long period = invoicing.openPeriod(sub).orElseThrow().id();

    var open = api.post("admin", "/v1/periods/" + period + "/rerate", null);
    assertThat(open.status()).isEqualTo(409);
    assertThat(open.code()).isEqualTo("period_not_invoiced");
    assertThat(api.post("viewer", "/v1/periods/" + period + "/rerate", null).status()).isEqualTo(403);
    assertThat(api.post("admin", "/v1/periods/999999999/rerate", null).code()).isEqualTo("period_not_found");

    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    invoicing.finalizePeriod(period);
    assertThat(api.post("admin", "/v1/periods/" + period + "/rerate", null).status()).isEqualTo(204);

    clock.set(Instant.parse("2027-02-06T00:00:00Z"));
    ingest(customer.ref(), 2_000, "2027-01-15T00:00:00Z");
    var adjustment = api.post("admin", "/v1/periods/" + period + "/rerate", null);
    assertThat(adjustment.status()).as(adjustment.raw()).isEqualTo(201);
    assertThat(adjustment.json().path("type").asString()).isEqualTo("ADJUSTMENT");
    assertEquals(100, adjustment.json().path("totalMinor").asLong()); // 1,000 x 0 + 1,000 x 1000µ

    var docs = api.get("viewer", "/v1/periods/" + period + "/documents");
    assertThat(docs.status()).isEqualTo(200);
    assertThat(docs.json().size()).isEqualTo(2);
    assertThat(docs.json().get(0).path("type").asString()).isEqualTo("INVOICE");
    assertThat(docs.json().get(1).path("type").asString()).isEqualTo("ADJUSTMENT");
    assertThat(api.get("viewer", "/v1/periods/999999999/documents").code()).isEqualTo("period_not_found");
  }
}
