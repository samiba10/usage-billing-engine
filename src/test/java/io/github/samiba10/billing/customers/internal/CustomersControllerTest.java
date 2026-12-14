package io.github.samiba10.billing.customers.internal;

import static io.github.samiba10.billing.support.CatalogFixtures.PRO_PRICES;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.PostgresTestConfig;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfig.class)
class CustomersControllerTest {

  @LocalServerPort int port;

  @Test
  void customerLifecycleOverHttp() {
    var api = new Api(port);
    CatalogFixtures.ensureApiCallsMeter(api);
    String plan = CatalogFixtures.uniquePlanCode("pro");
    CatalogFixtures.createPlan(api, plan);
    CatalogFixtures.createVersion(api, plan, "2026-12-01T00:00:00Z", PRO_PRICES);
    String ref = "cust-" + UUID.randomUUID();

    var created = api.post("admin", "/v1/customers", "{\"externalRef\": \"" + ref + "\", \"name\": \"Acme\"}");
    assertThat(created.status()).as(created.raw()).isEqualTo(201);
    long id = created.json().path("id").asLong();
    assertThat(api.post("admin", "/v1/customers", "{\"externalRef\": \"" + ref + "\", \"name\": \"Again\"}").code())
        .isEqualTo("customer_exists");

    var sub = api.post("admin", "/v1/customers/" + id + "/subscriptions",
        "{\"planCode\": \"" + plan + "\", \"startAt\": \"2027-01-31T10:00:00Z\"}");
    assertThat(sub.status()).as(sub.raw()).isEqualTo(201);
    assertThat(sub.json().path("anchorDay").asInt()).isEqualTo(31);
    long subId = sub.json().path("id").asLong();

    var cancel = api.post("admin", "/v1/subscriptions/" + subId + "/cancel", "{\"at\": \"2027-03-01T00:00:00Z\"}");
    assertThat(cancel.status()).as(cancel.raw()).isEqualTo(200);

    var detail = api.get("viewer", "/v1/customers/" + id);
    assertThat(detail.status()).isEqualTo(200);
    assertThat(detail.json().path("externalRef").asString()).isEqualTo(ref);
    assertThat(detail.json().path("subscriptions").get(0).path("cancelledAt").asString()).isEqualTo("2027-03-01T00:00:00Z");

    assertThat(api.get("viewer", "/v1/customers").raw()).contains(ref);
    assertThat(api.get("viewer", "/v1/customers/999999999").code()).isEqualTo("customer_not_found");
    assertThat(api.post("viewer", "/v1/customers", "{\"externalRef\": \"x\", \"name\": \"X\"}").status()).isEqualTo(403);
    assertThat(api.post("admin", "/v1/subscriptions/999999999/plan-changes",
        "{\"planCode\": \"" + plan + "\", \"effectiveAt\": \"2027-03-01T00:00:00Z\"}").code()).isEqualTo("subscription_not_found");
  }
}
