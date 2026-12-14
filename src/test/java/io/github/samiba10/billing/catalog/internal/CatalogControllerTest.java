package io.github.samiba10.billing.catalog.internal;

import static io.github.samiba10.billing.support.CatalogFixtures.PRO_PRICES;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.catalog.CatalogApi;
import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.PostgresTestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfig.class)
class CatalogControllerTest {

  @LocalServerPort int port;
  @Autowired CatalogApi catalog;

  private Api api;
  private String plan;

  @BeforeEach
  void setUp() {
    api = new Api(port);
    CatalogFixtures.ensureApiCallsMeter(api);
    plan = CatalogFixtures.uniquePlanCode("basic");
    CatalogFixtures.createPlan(api, plan);
  }

  @Test
  void metersAreCreatedListedAndUnique() {
    String code = "seats_" + plan.substring(plan.length() - 8);
    var created = api.post("admin", "/v1/meters",
        "{\"code\": \"" + code + "\", \"unit\": \"seat\", \"aggregation\": \"MAX\"}");
    assertThat(created.status()).as(created.raw()).isEqualTo(201);
    assertThat(created.json().path("aggregation").asString()).isEqualTo("MAX");

    var list = api.get("viewer", "/v1/meters");
    assertThat(list.status()).isEqualTo(200);
    assertThat(list.raw()).contains("\"" + code + "\"", "\"api_calls\"");

    var duplicate = api.post("admin", "/v1/meters",
        "{\"code\": \"" + code + "\", \"unit\": \"seat\", \"aggregation\": \"MAX\"}");
    assertThat(duplicate.status()).isEqualTo(409);
    assertThat(duplicate.code()).isEqualTo("meter_exists");
  }

  @Test
  void unknownAggregationIs400() {
    var r = api.post("admin", "/v1/meters", "{\"code\": \"x_meter\", \"unit\": \"u\", \"aggregation\": \"AVG\"}");
    assertThat(r.status()).isEqualTo(400);
    assertThat(r.code()).isEqualTo("validation_failed");
  }

  @Test
  void plansListsCodesWithVersionCounts() {
    CatalogFixtures.createVersion(api, plan, "2026-12-01T00:00:00Z", PRO_PRICES);
    CatalogFixtures.createVersion(api, plan, "2027-01-01T00:00:00Z", PRO_PRICES.replace("49000000", "59000000"));

    var r = api.get("viewer", "/v1/plans");
    assertThat(r.status()).isEqualTo(200);
    var codes = new java.util.ArrayList<String>();
    r.json().forEach(p -> codes.add(p.path("code").asString()));
    assertThat(codes).isSorted().contains(plan);
    var mine = r.json().valueStream().filter(p -> p.path("code").asString().equals(plan)).findFirst().orElseThrow();
    assertThat(mine.path("name").asString()).isEqualTo("Pro");
    assertThat(mine.path("versions").asInt()).isEqualTo(2);
  }

  @Test
  void duplicatePlanIs409() {
    var r = api.post("admin", "/v1/plans", "{\"code\": \"" + plan + "\", \"name\": \"Again\"}");
    assertThat(r.status()).isEqualTo(409);
    assertThat(r.code()).isEqualTo("plan_exists");
  }

  @Test
  void versionsAreNumberedAndListed() {
    CatalogFixtures.createVersion(api, plan, "2026-12-01T00:00:00Z", PRO_PRICES);
    CatalogFixtures.createVersion(api, plan, "2027-01-01T00:00:00Z", PRO_PRICES.replace("49000000", "59000000"));

    var list = api.get("viewer", "/v1/plans/" + plan + "/versions");
    assertThat(list.status()).isEqualTo(200);
    assertThat(list.json().size()).isEqualTo(2);
    assertThat(list.json().get(0).path("version").asInt()).isEqualTo(1);
    assertThat(list.json().get(1).path("version").asInt()).isEqualTo(2);

    var one = api.get("viewer", "/v1/plans/" + plan + "/versions/2");
    assertThat(one.status()).isEqualTo(200);
    assertThat(one.json().path("prices").get(0).path("amountMicros").asLong()).isEqualTo(59_000_000L);
  }

  @Test
  void invalidTiersAre400InvalidPlan() {
    var r = api.post("admin", "/v1/plans/" + plan + "/versions", """
        {"effectiveFrom": "2026-12-01T00:00:00Z", "prices": [
          {"type": "TIERED", "meterCode": "api_calls", "tiers": [
            {"fromQty": 0, "toQty": 1000, "unitPriceMicros": 0},
            {"fromQty": 1500, "toQty": null, "unitPriceMicros": 500}]}]}""");
    assertThat(r.status()).isEqualTo(400);
    assertThat(r.code()).isEqualTo("invalid_plan");
    assertThat(r.json().path("message").asString()).contains("contiguous");
  }

  @Test
  void missingEffectiveFromIs400() {
    var r = api.post("admin", "/v1/plans/" + plan + "/versions", "{\"prices\": " + PRO_PRICES + "}");
    assertThat(r.status()).isEqualTo(400);
    assertThat(r.code()).isEqualTo("validation_failed");
  }

  @Test
  void unknownPlanIs404() {
    var r = api.post("admin", "/v1/plans/no-such-plan/versions",
        "{\"effectiveFrom\": \"2026-12-01T00:00:00Z\", \"prices\": " + PRO_PRICES + "}");
    assertThat(r.status()).isEqualTo(404);
    assertThat(r.code()).isEqualTo("plan_not_found");
    assertThat(api.get("viewer", "/v1/plans/" + plan + "/versions/9").code()).isEqualTo("version_not_found");
  }

  @Test
  void noEndpointChangesALockedVersion() {
    long id = CatalogFixtures.createVersion(api, plan, "2026-12-01T00:00:00Z", PRO_PRICES);
    catalog.lock(id);
    String before = api.get("viewer", "/v1/plans/" + plan + "/versions/1").raw();

    String path = "/v1/plans/" + plan + "/versions/1";
    String body = "{\"effectiveFrom\": \"2026-12-01T00:00:00Z\", \"prices\": " + PRO_PRICES.replace("49000000", "1") + "}";
    for (String method : new String[] {"PUT", "PATCH", "DELETE", "POST"}) {
      assertThat(api.send("admin", method, path, body).status()).as(method).isEqualTo(405);
    }
    assertThat(api.get("viewer", "/v1/plans/" + plan + "/versions/1").raw()).isEqualTo(before);
  }
}
