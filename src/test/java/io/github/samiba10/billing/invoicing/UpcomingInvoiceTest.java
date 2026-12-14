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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "billing.ingestion.api-key=" + IngestionFixtures.API_KEY)
@Import({PostgresTestConfig.class, TestClockConfig.class})
class UpcomingInvoiceTest {

  @LocalServerPort int port;
  @Autowired InvoicingApi invoicing;
  @Autowired IngestionPort ingestion;
  @Autowired MutableClock clock;

  private Api api;

  @BeforeEach
  void setUp() {
    api = new Api(port);
    clock.set(TestClockConfig.START);
  }

  private void ingest(String customerRef, long quantity, String occurredAt) {
    var result = ingestion.ingest(List.of(
        new EventInput(UUID.randomUUID().toString(), customerRef, "api_calls", quantity, Instant.parse(occurredAt))));
    assertThat(result.get(0).status()).isEqualTo(IngestStatus.ACCEPTED);
  }

  @Test
  void upcomingMidPeriodEqualsWhatFinalizeLaterProduces() {
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), "2027-01-01T00:00:00Z");
    clock.set(Instant.parse("2027-01-10T00:00:00Z"));
    ingest(customer.ref(), 4_000, "2027-01-03T00:00:00Z");
    ingest(customer.ref(), 8_000, "2027-01-09T00:00:00Z");

    var r = api.get("viewer", "/v1/customers/" + customer.id() + "/invoices/upcoming");
    assertThat(r.status()).as(r.raw()).isEqualTo(200);
    assertThat(r.json().path("number").isNull()).isTrue();
    assertEquals(5900, r.json().path("totalMinor").asLong()); // 4900 + 9,000 x 1000µ + 2,000 x 500µ = 1000

    var upcoming = invoicing.upcoming(customer.id());
    assertThat(upcoming.number()).isNull();
    assertThat(upcoming.finalizedAt()).isNull();
    assertEquals(0, upcoming.id());

    clock.set(Instant.parse("2027-02-02T01:00:00Z"));
    var invoice = invoicing.finalizePeriod(invoicing.openPeriod(sub).orElseThrow().id());
    assertThat(invoice.number()).startsWith("INV-");
    assertThat(invoice.lines()).isEqualTo(upcoming.lines());
    assertEquals(upcoming.totalMinor(), invoice.totalMinor());
    assertEquals(upcoming.inputsHash(), invoice.inputsHash());
    assertEquals(upcoming.periodId(), invoice.periodId());
  }

  @Test
  void overflowIs422NotAWrappedNumber() {
    var customer = newCustomer(api);
    String huge = newPlan(api, "huge", """
        [{"type": "PER_UNIT", "meterCode": "api_calls", "amountMicros": %d}]""".formatted(Long.MAX_VALUE / 2));
    subscribe(api, customer.id(), huge, "2027-01-01T00:00:00Z");
    for (int i = 0; i < 3; i++) {
      ingest(customer.ref(), 1, "2027-01-02T00:00:00Z");
    }
    var r = api.get("viewer", "/v1/customers/" + customer.id() + "/invoices/upcoming");
    assertThat(r.status()).as(r.raw()).isEqualTo(422);
    assertThat(r.code()).isEqualTo("amount_overflow");
  }

  @Test
  void noOpenPeriodIs404() {
    var customer = newCustomer(api);
    var r = api.get("viewer", "/v1/customers/" + customer.id() + "/invoices/upcoming");
    assertThat(r.status()).isEqualTo(404);
    assertThat(r.code()).isEqualTo("no_open_period");
    assertThat(api.get("viewer", "/v1/customers/999999999/invoices/upcoming").code()).isEqualTo("customer_not_found");
  }

  @Test
  void invoicesAreListedByCustomerAndFoundByNumber() {
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), "2027-01-01T00:00:00Z");
    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    var invoice = invoicing.finalizePeriod(invoicing.openPeriod(sub).orElseThrow().id());

    var list = api.get("viewer", "/v1/invoices?customerId=" + customer.id());
    assertThat(list.status()).isEqualTo(200);
    assertThat(list.json().size()).isEqualTo(1);
    assertThat(list.json().get(0).path("number").asString()).isEqualTo(invoice.number());

    var one = api.get("viewer", "/v1/invoices/" + invoice.number());
    assertThat(one.status()).isEqualTo(200);
    assertEquals(4900, one.json().path("totalMinor").asLong());
    assertThat(one.json().path("lines").size()).isEqualTo(2);

    assertThat(api.get("viewer", "/v1/invoices/INV-999999").code()).isEqualTo("invoice_not_found");
    assertThat(api.get("viewer", "/v1/invoices?customerId=999999999").code()).isEqualTo("customer_not_found");
    assertThat(api.get(null, "/v1/invoices/" + invoice.number()).status()).isEqualTo(401);
  }
}
