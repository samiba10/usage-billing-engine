package io.github.samiba10.billing.usage;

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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** {@code GET /v1/customers/{id}/usage}: the dashboard's usage panel, over the same totals billing uses. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({PostgresTestConfig.class, TestClockConfig.class})
class UsageControllerTest {

  @LocalServerPort int port;
  @Autowired IngestionPort ingestion;
  @Autowired MutableClock clock;

  private void ingest(String customerRef, long quantity, String occurredAt) {
    var result = ingestion.ingest(List.of(
        new EventInput(UUID.randomUUID().toString(), customerRef, "api_calls", quantity, Instant.parse(occurredAt))));
    assertThat(result.get(0).status()).isEqualTo(IngestStatus.ACCEPTED);
  }

  @Test
  void usageForARange() {
    var api = new Api(port);
    var customer = newCustomer(api);
    subscribe(api, customer.id(), newPlan(api, "pro", CatalogFixtures.PRO_PRICES), "2027-01-01T00:00:00Z");
    clock.set(Instant.parse("2027-02-10T00:00:00Z"));
    ingest(customer.ref(), 100, "2027-01-10T00:00:00Z");
    ingest(customer.ref(), 200, "2027-01-31T23:59:59Z");
    ingest(customer.ref(), 50, "2027-02-01T00:00:00Z"); // `to` is exclusive

    String january = "/v1/customers/" + customer.id() + "/usage?from=2027-01-01T00:00:00Z&to=2027-02-01T00:00:00Z";
    var r = api.get("viewer", january);
    assertThat(r.status()).as(r.raw()).isEqualTo(200);
    assertThat(r.json().path("byMeter").path("api_calls").asLong()).isEqualTo(300);
    assertThat(r.json().path("eventCount").asLong()).isEqualTo(2);

    String base = "/v1/customers/" + customer.id() + "/usage";
    assertThat(api.get("viewer", base + "?from=2027-01-01T00:00:00Z&to=2027-01-01T00:00:00Z").code())
        .isEqualTo("validation_failed");
    assertThat(api.get("viewer", base + "?from=2027-02-01T00:00:00Z&to=2027-01-01T00:00:00Z").code())
        .isEqualTo("validation_failed");
    assertThat(api.get("viewer", base + "?from=2027-01-01T00:00:00Z").code()).isEqualTo("validation_failed");
    assertThat(api.get("viewer", base + "?from=yesterday&to=2027-01-01T00:00:00Z").code()).isEqualTo("validation_failed");
    var unknown = api.get("viewer", "/v1/customers/999999999/usage?from=2027-01-01T00:00:00Z&to=2027-02-01T00:00:00Z");
    assertThat(unknown.status()).isEqualTo(404);
    assertThat(unknown.code()).isEqualTo("customer_not_found");
  }
}
