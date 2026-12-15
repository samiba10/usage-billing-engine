package io.github.samiba10.billing.reconciliation;

import static io.github.samiba10.billing.support.InvoicingFixtures.newCustomer;
import static io.github.samiba10.billing.support.InvoicingFixtures.newPlan;
import static io.github.samiba10.billing.support.InvoicingFixtures.subscribe;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.ingestion.EventInput;
import io.github.samiba10.billing.ingestion.IngestStatus;
import io.github.samiba10.billing.ingestion.IngestionPort;
import io.github.samiba10.billing.invoicing.InvoicingApi;
import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.IngestionFixtures;
import io.github.samiba10.billing.support.InvoicingFixtures.Customer;
import io.github.samiba10.billing.support.MutableClock;
import io.github.samiba10.billing.support.PostgresTestConfig;
import io.github.samiba10.billing.support.TestClockConfig;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

/** The event explorer through its REST endpoint: one row per stored event, with derived flags (ADR-6). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "billing.ingestion.api-key=" + IngestionFixtures.API_KEY)
@Import({PostgresTestConfig.class, TestClockConfig.class})
class EventExplorerTest {

  @LocalServerPort int port;
  @Autowired IngestionPort ingestion;
  @Autowired InvoicingApi invoicing;
  @Autowired MutableClock clock;

  private Api api;
  private Customer customer;
  private long january;
  private long february;

  /**
   * One customer on `pro` (prices api_calls only) from 1 Jan 2027: an on-time January event sent three
   * times, a storage_gb event, an event from before the subscription, January invoiced on 2 Feb, then a
   * January event and a February event (February still OPEN) that arrive on 5 Feb.
   */
  @BeforeEach
  void setUp() {
    api = new Api(port);
    var r = api.post("admin", "/v1/meters", """
        {"code": "storage_gb", "unit": "GB", "aggregation": "MAX"}""");
    assertThat(r.status()).isIn(201, 409);
    customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), "2027-01-01T00:00:00Z");

    clock.set(Instant.parse("2027-01-31T00:00:00Z"));
    ingest("a-ontime", "api_calls", 2_000, "2027-01-20T10:00:00Z", IngestStatus.ACCEPTED);
    ingest("a-storage", "storage_gb", 300, "2027-01-10T00:00:00Z", IngestStatus.ACCEPTED);
    ingest("b-before", "api_calls", 5, "2026-12-20T00:00:00Z", IngestStatus.ACCEPTED);
    ingest("a-ontime", "api_calls", 2_000, "2027-01-20T10:00:00Z", IngestStatus.DUPLICATE);
    ingest("a-ontime", "api_calls", 2_000, "2027-01-20T10:00:00Z", IngestStatus.DUPLICATE);

    january = invoicing.openPeriod(sub).orElseThrow().id();
    clock.set(Instant.parse("2027-02-02T00:00:00Z"));
    invoicing.finalizePeriod(january);

    clock.set(Instant.parse("2027-02-05T00:00:00Z"));
    ingest("a-late", "api_calls", 1_000, "2027-01-25T00:00:00Z", IngestStatus.ACCEPTED);
    ingest("a-feb", "api_calls", 7, "2027-02-03T00:00:00Z", IngestStatus.ACCEPTED);
    february = invoicing.openPeriod(sub).orElseThrow().id();
  }

  private void ingest(String id, String meter, long quantity, String occurredAt, IngestStatus expected) {
    var result = ingestion.ingest(List.of(new EventInput(id, customer.ref(), meter, quantity, Instant.parse(occurredAt))));
    assertThat(result.get(0).status()).isEqualTo(expected);
  }

  private JsonNode explore(String query) {
    var r = api.get("viewer", "/v1/explorer/events?customerId=" + customer.id() + query);
    assertThat(r.status()).as(r.raw()).isEqualTo(200);
    return r.json();
  }

  private static List<String> ids(JsonNode rows) {
    var ids = new ArrayList<String>();
    rows.forEach(row -> ids.add(row.path("eventId").asString()));
    return ids;
  }

  @Test
  void flagsEachEventNewestFirst() {
    JsonNode rows = explore("");
    assertThat(ids(rows)).containsExactly("a-feb", "a-late", "a-ontime", "a-storage", "b-before");

    JsonNode open = rows.get(0);
    assertThat(open.path("late").asBoolean()).isFalse(); // its period is still OPEN
    assertThat(open.path("unbilledReason").isNull()).isTrue();
    assertThat(open.path("periodId").asLong()).isEqualTo(february);

    JsonNode late = rows.get(1);
    assertThat(late.path("late").asBoolean()).isTrue();
    assertThat(late.path("unbilledReason").isNull()).isTrue();
    assertThat(late.path("periodId").asLong()).isEqualTo(january);
    assertThat(late.path("receivedAt").asString()).isEqualTo("2027-02-05T00:00:00Z");

    JsonNode onTime = rows.get(2);
    assertThat(onTime.path("late").asBoolean()).isFalse();
    assertThat(onTime.path("unbilledReason").isNull()).isTrue();
    assertThat(onTime.path("periodId").asLong()).isEqualTo(january);
    assertThat(onTime.path("duplicateCount").asInt()).isEqualTo(2);
    assertThat(onTime.path("meterCode").asString()).isEqualTo("api_calls");
    assertThat(onTime.path("quantity").asLong()).isEqualTo(2_000);
    assertThat(onTime.path("occurredAt").asString()).isEqualTo("2027-01-20T10:00:00Z");

    JsonNode storage = rows.get(3);
    assertThat(storage.path("unbilledReason").asString()).isEqualTo("meter_not_priced");
    assertThat(storage.path("late").asBoolean()).isFalse();
    assertThat(storage.path("periodId").asLong()).isEqualTo(january);
    assertThat(storage.path("duplicateCount").asInt()).isZero();

    JsonNode before = rows.get(4);
    assertThat(before.path("unbilledReason").asString()).isEqualTo("no_subscription");
    assertThat(before.path("periodId").isNull()).isTrue();
    assertThat(before.path("late").asBoolean()).isFalse();
  }

  @Test
  void eventIdPrefixAndLimit() {
    assertThat(ids(explore("&eventId=a-"))).containsExactly("a-feb", "a-late", "a-ontime", "a-storage");
    assertThat(ids(explore("&eventId=a-o"))).containsExactly("a-ontime");
    // LIKE wildcards in the prefix are matched literally
    assertThat(ids(explore("&eventId=%25"))).isEmpty();
    assertThat(ids(explore("&eventId=_-"))).isEmpty();
    assertThat(ids(explore("&limit=2"))).containsExactly("a-feb", "a-late");
  }

  @Test
  void refusesBadQueries() {
    assertThat(api.get("viewer", "/v1/explorer/events").code()).isEqualTo("validation_failed");
    var r = api.get("viewer", "/v1/explorer/events?customerId=" + customer.id() + "&limit=0");
    assertThat(r.status()).isEqualTo(400);
    assertThat(r.code()).isEqualTo("validation_failed");
    assertThat(api.get("viewer", "/v1/explorer/events?customerId=" + customer.id() + "&limit=501").status()).isEqualTo(400);
    var unknown = api.get("viewer", "/v1/explorer/events?customerId=999999999");
    assertThat(unknown.status()).isEqualTo(404);
    assertThat(unknown.code()).isEqualTo("customer_not_found");
  }
}
