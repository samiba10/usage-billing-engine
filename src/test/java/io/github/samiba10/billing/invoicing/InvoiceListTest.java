package io.github.samiba10.billing.invoicing;

import static io.github.samiba10.billing.support.InvoicingFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.ingestion.EventInput;
import io.github.samiba10.billing.ingestion.IngestStatus;
import io.github.samiba10.billing.ingestion.IngestionPort;
import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.MutableClock;
import io.github.samiba10.billing.support.PostgresTestConfig;
import io.github.samiba10.billing.support.TestClockConfig;
import java.time.Instant;
import java.util.ArrayList;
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
 * The dashboard's lists (latest documents, a customer's periods) and the "Run now" job triggers. Its own
 * context and database, so the job counts and document numbers are exact; the tests run in order.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "spring.application.name=invoice-list-test")
@Import({PostgresTestConfig.class, TestClockConfig.class})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class InvoiceListTest {

  private static final String JAN_1 = "2027-01-01T00:00:00Z";

  @LocalServerPort int port;
  @Autowired InvoicingApi invoicing;
  @Autowired IngestionPort ingestion;
  @Autowired MutableClock clock;

  private Api api() {
    return new Api(port);
  }

  /** A customer on a fresh `pro` plan from 1 January; returns it and its subscription id. */
  private record Subscribed(Customer customer, String planCode, long subscriptionId) {}

  private Subscribed subscribed() {
    var api = api();
    var customer = newCustomer(api);
    String plan = newPlan(api, "pro", CatalogFixtures.PRO_PRICES);
    return new Subscribed(customer, plan, subscribe(api, customer.id(), plan, JAN_1));
  }

  @Test
  @Order(1)
  void closeDueRunsTheJob() {
    clock.set(Instant.parse("2027-01-15T00:00:00Z"));
    subscribed();
    subscribed();
    var api = api();
    var notYet = api.post("admin", "/v1/periods/close-due", null);
    assertThat(notYet.status()).as(notYet.raw()).isEqualTo(200);
    assertThat(notYet.json().path("count").asInt()).isZero();

    clock.set(Instant.parse("2027-02-02T00:00:00Z")); // January ended, grace (24 h) passed
    assertThat(api.post("viewer", "/v1/periods/close-due", null).status()).isEqualTo(403);
    var run = api.post("admin", "/v1/periods/close-due", null);
    assertThat(run.status()).as(run.raw()).isEqualTo(200);
    assertThat(run.json().path("count").asInt()).isEqualTo(2);
    assertThat(run.json().path("millis").asLong()).isGreaterThanOrEqualTo(0);

    assertThat(api.post("admin", "/v1/periods/close-due", null).json().path("count").asInt()).isZero();
  }

  @Test
  @Order(2)
  void latestDocumentsNewestFirst() {
    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    var third = subscribed();
    invoicing.finalizePeriod(invoicing.openPeriod(third.subscriptionId()).orElseThrow().id());
    var api = api();

    var all = api.get("viewer", "/v1/invoices");
    assertThat(all.status()).as(all.raw()).isEqualTo(200);
    assertThat(numbers(all)).containsExactly("INV-000003", "INV-000002", "INV-000001");
    assertThat(numbers(api.get("viewer", "/v1/invoices?limit=2"))).containsExactly("INV-000003", "INV-000002");
    assertThat(api.get("viewer", "/v1/invoices?limit=0").code()).isEqualTo("validation_failed");
    assertThat(api.get("viewer", "/v1/invoices?limit=501").code()).isEqualTo("validation_failed");

    // with customerId: that customer's documents, in number order (unchanged)
    var own = api.get("viewer", "/v1/invoices?customerId=" + third.customer().id());
    assertThat(numbers(own)).containsExactly("INV-000003");
  }

  @Test
  @Order(3)
  void periodsOfACustomer() {
    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    var s = subscribed();
    invoicing.finalizePeriod(invoicing.openPeriod(s.subscriptionId()).orElseThrow().id());
    var api = api();

    var r = api.get("viewer", "/v1/customers/" + s.customer().id() + "/periods");
    assertThat(r.status()).as(r.raw()).isEqualTo(200);
    assertThat(r.json().size()).isEqualTo(2);
    assertThat(r.json().get(0).path("state").asString()).isEqualTo("OPEN");
    assertThat(r.json().get(0).path("from").asString()).isEqualTo("2027-02-01T00:00:00Z");
    assertThat(r.json().get(1).path("state").asString()).isEqualTo("INVOICED");
    assertThat(r.json().get(1).path("from").asString()).isEqualTo(JAN_1);
    assertThat(api.get("viewer", "/v1/customers/999999999/periods").code()).isEqualTo("customer_not_found");
  }

  @Test
  @Order(4)
  void rerateDueIssuesAdjustments() {
    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    var s = subscribed();
    invoicing.finalizePeriod(invoicing.openPeriod(s.subscriptionId()).orElseThrow().id());
    var api = api();
    assertThat(api.post("admin", "/v1/periods/rerate-due", null).json().path("count").asInt()).isZero();

    // 2,000 api_calls that occurred in January arrive on 5 February, after the invoice
    clock.set(Instant.parse("2027-02-05T00:00:00Z"));
    var late = ingestion.ingest(List.of(new EventInput(UUID.randomUUID().toString(), s.customer().ref(), "api_calls",
        2_000, Instant.parse("2027-01-20T00:00:00Z"))));
    assertThat(late.get(0).status()).isEqualTo(IngestStatus.ACCEPTED);

    assertThat(api.post("viewer", "/v1/periods/rerate-due", null).status()).isEqualTo(403);
    var run = api.post("admin", "/v1/periods/rerate-due", null);
    assertThat(run.status()).as(run.raw()).isEqualTo(200);
    assertThat(run.json().path("count").asInt()).isEqualTo(1);
    assertThat(run.json().path("millis").asLong()).isGreaterThanOrEqualTo(0);
    assertThat(numbers(api.get("viewer", "/v1/invoices?limit=1"))).containsExactly("INV-000006");

    assertThat(api.post("admin", "/v1/periods/rerate-due", null).json().path("count").asInt()).isZero();

    // a correction that keeps every price: the period is a candidate, but nothing differs -> no adjustment
    long january = invoicing.periodsOfCustomer(s.customer().id()).get(1).id();
    var r = api.post("admin", "/v1/plans/" + s.planCode() + "/versions/1/corrections",
        "{\"prices\": " + CatalogFixtures.PRO_PRICES + "}");
    assertThat(r.status()).as(r.raw()).isEqualTo(201);
    assertThat(invoicing.periodsNeedingRerate()).containsExactly(january);
    assertThat(api.post("admin", "/v1/periods/rerate-due", null).json().path("count").asInt()).isZero();
    assertThat(numbers(api.get("viewer", "/v1/invoices?limit=1"))).containsExactly("INV-000006");
  }

  private static List<String> numbers(Api.Result r) {
    assertThat(r.status()).as(r.raw()).isEqualTo(200);
    var numbers = new ArrayList<String>();
    r.json().forEach(doc -> numbers.add(doc.path("number").asString()));
    return numbers;
  }
}
