package io.github.samiba10.billing.reconciliation;

import static io.github.samiba10.billing.reconciliation.ReconStatus.MISMATCH;
import static io.github.samiba10.billing.reconciliation.ReconStatus.OK;
import static io.github.samiba10.billing.reconciliation.ReconStatus.UNBILLED;
import static io.github.samiba10.billing.support.InvoicingFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.samiba10.billing.ingestion.EventInput;
import io.github.samiba10.billing.ingestion.IngestStatus;
import io.github.samiba10.billing.ingestion.IngestionPort;
import io.github.samiba10.billing.invoicing.InvoicingApi;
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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "billing.ingestion.api-key=" + IngestionFixtures.API_KEY)
@Import({PostgresTestConfig.class, TestClockConfig.class})
class ReconciliationTest {

  private static final String JAN_1 = "2027-01-01T00:00:00Z";

  @LocalServerPort int port;
  @Autowired ReconciliationApi reconciliation;
  @Autowired InvoicingApi invoicing;
  @Autowired IngestionPort ingestion;
  @Autowired MutableClock clock;

  private Api api;

  @BeforeEach
  void setUp() {
    api = new Api(port);
    clock.set(Instant.parse("2027-01-31T00:00:00Z"));
  }

  private void ingest(String customerRef, String meter, long quantity, String occurredAt) {
    var result = ingestion.ingest(List.of(
        new EventInput(UUID.randomUUID().toString(), customerRef, meter, quantity, Instant.parse(occurredAt))));
    assertThat(result.get(0).status()).isEqualTo(IngestStatus.ACCEPTED);
  }

  private long januaryInvoiced(long subscriptionId, String closeAt) {
    long period = invoicing.openPeriod(subscriptionId).orElseThrow().id();
    clock.set(Instant.parse(closeAt));
    invoicing.finalizePeriod(period);
    return period;
  }

  @Test
  void lateUsageIsAMismatchUntilReRatedThenOk() {
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), JAN_1);
    ingest(customer.ref(), "api_calls", 15_000, "2027-01-20T10:00:00Z");
    long period = januaryInvoiced(sub, "2027-02-02T00:00:00Z");
    assertThat(reconciliation.run(period)).containsExactly(
        new ReconciliationRow(period, customer.id(), "api_calls", 15_000, 15_000, 0, OK));

    clock.set(Instant.parse("2027-02-05T00:00:00Z"));
    ingest(customer.ref(), "api_calls", 1_000, "2027-01-20T12:00:00Z");
    assertThat(reconciliation.run(period)).containsExactly(
        new ReconciliationRow(period, customer.id(), "api_calls", 16_000, 15_000, 1_000, MISMATCH));

    invoicing.rerate(period).orElseThrow();
    assertThat(reconciliation.run(period)).containsExactly(
        new ReconciliationRow(period, customer.id(), "api_calls", 16_000, 16_000, 0, OK));
  }

  @Test
  void usageOnAMeterThePlanDoesNotPriceIsUnbilled() {
    var r = api.post("admin", "/v1/meters", """
        {"code": "storage_gb", "unit": "GB", "aggregation": "SUM"}""");
    assertThat(r.status()).isIn(201, 409);
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), JAN_1);
    ingest(customer.ref(), "api_calls", 2_000, "2027-01-10T00:00:00Z");
    ingest(customer.ref(), "storage_gb", 300, "2027-01-10T00:00:00Z");
    long period = januaryInvoiced(sub, "2027-02-02T00:00:00Z");

    assertThat(reconciliation.run(period)).containsExactly(
        new ReconciliationRow(period, customer.id(), "api_calls", 2_000, 2_000, 0, OK),
        new ReconciliationRow(period, customer.id(), "storage_gb", 300, 0, 300, UNBILLED));
  }

  @Test
  void maxMetersAreComparedPerSegment() {
    var r = api.post("admin", "/v1/meters", """
        {"code": "seats", "unit": "seat", "aggregation": "MAX"}""");
    assertThat(r.status()).isIn(201, 409);
    String seatsPrice = """
        [{"type": "PER_UNIT", "meterCode": "seats", "amountMicros": %d}]""";
    String team = newPlan(api, "team", seatsPrice.formatted(10_000_000));
    String biz = newPlan(api, "biz", seatsPrice.formatted(20_000_000));
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), team, JAN_1);
    changePlan(api, sub, biz, "2027-01-16T00:00:00Z");
    ingest(customer.ref(), "seats", 5, "2027-01-05T00:00:00Z");
    ingest(customer.ref(), "seats", 3, "2027-01-20T00:00:00Z");
    long period = januaryInvoiced(sub, "2027-02-02T00:00:00Z");

    // peak 5 on team, peak 3 on biz: billed 5 + 3; the period-wide peak (5) would be a false mismatch
    assertThat(reconciliation.run(period)).containsExactly(
        new ReconciliationRow(period, customer.id(), "seats", 8, 8, 0, OK));
  }

  @Test
  void usageAfterACancellationIsUnbilled() {
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), JAN_1);
    cancel(api, sub, "2027-01-21T00:00:00Z");
    ingest(customer.ref(), "api_calls", 2_000, "2027-01-10T00:00:00Z");
    ingest(customer.ref(), "api_calls", 500, "2027-01-25T00:00:00Z"); // no subscription any more
    long period = januaryInvoiced(sub, "2027-01-22T00:00:00Z");

    assertThat(reconciliation.run(period)).containsExactly(
        new ReconciliationRow(period, customer.id(), "api_calls", 2_000, 2_000, 0, OK),
        new ReconciliationRow(period, customer.id(), "api_calls", 500, 0, 500, UNBILLED));
  }

  @Test
  void onlyInvoicedPeriodsCanBeReconciled() {
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), JAN_1);
    long open = invoicing.openPeriod(sub).orElseThrow().id();
    assertThatThrownBy(() -> reconciliation.run(open))
        .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("period_not_invoiced"));
    assertThatThrownBy(() -> reconciliation.run(999_999_999))
        .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("period_not_found"));
  }

  @Test
  void restRunsEverythingAndFiltersTheLatestRunByStatus() {
    var customer = newCustomer(api);
    long sub = subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), JAN_1);
    ingest(customer.ref(), "api_calls", 3_000, "2027-01-10T00:00:00Z");
    long period = januaryInvoiced(sub, "2027-02-02T00:00:00Z");
    clock.set(Instant.parse("2027-02-05T00:00:00Z"));
    ingest(customer.ref(), "api_calls", 7, "2027-01-11T00:00:00Z");

    assertThat(api.post("viewer", "/v1/reconciliation/run", null).status()).isEqualTo(403);
    var run = api.post("admin", "/v1/reconciliation/run", null);
    assertThat(run.status()).as(run.raw()).isEqualTo(200);

    var mismatches = api.get("viewer", "/v1/reconciliation?status=MISMATCH");
    assertThat(mismatches.status()).isEqualTo(200);
    var mine = new java.util.ArrayList<tools.jackson.databind.JsonNode>();
    mismatches.json().forEach(row -> {
      assertThat(row.path("status").asString()).isEqualTo("MISMATCH");
      if (row.path("periodId").asLong() == period) {
        mine.add(row);
      }
    });
    assertThat(mine).hasSize(1);
    assertThat(mine.get(0).path("diff").asLong()).isEqualTo(7);

    var all = api.get("viewer", "/v1/reconciliation");
    assertThat(all.json().size()).isGreaterThanOrEqualTo(mismatches.json().size());
    var bad = api.get("viewer", "/v1/reconciliation?status=NOPE");
    assertThat(bad.status()).isEqualTo(400);
    assertThat(bad.code()).isEqualTo("validation_failed");
  }
}
