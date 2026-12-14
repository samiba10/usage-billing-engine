package io.github.samiba10.billing.catalog;

import static io.github.samiba10.billing.support.CatalogFixtures.PRO_PRICES;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.PostgresTestConfig;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfig.class)
class CatalogApiTest {

  private static final String CORRECTED_PRICES = PRO_PRICES.replace("49000000", "39000000");

  @LocalServerPort int port;
  @Autowired CatalogApi catalog;

  private Api api;
  private String plan;
  private long v1;

  @BeforeEach
  void createProPlan() {
    api = new Api(port);
    CatalogFixtures.ensureApiCallsMeter(api);
    plan = CatalogFixtures.uniquePlanCode("pro");
    CatalogFixtures.createPlan(api, plan);
    v1 = CatalogFixtures.createVersion(api, plan, "2026-12-01T00:00:00Z", PRO_PRICES);
  }

  @Test
  void versionOneHoldsFlatAndTieredPrices() {
    var version = catalog.version(v1);
    assertThat(version.planCode()).isEqualTo(plan);
    assertThat(version.version()).isEqualTo(1);
    assertThat(version.effectiveFrom()).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
    assertThat(version.locked()).isFalse();
    assertThat(version.correctedById()).isNull();
    assertThat(version.prices()).hasSize(2);

    var flat = version.prices().get(0);
    assertThat(flat.type()).isEqualTo(PriceType.FLAT);
    assertThat(flat.meterCode()).isNull();
    assertThat(flat.amountMicros()).isEqualTo(49_000_000L);

    var tiered = version.prices().get(1);
    assertThat(tiered.type()).isEqualTo(PriceType.TIERED);
    assertThat(tiered.meterCode()).isEqualTo("api_calls");
    assertThat(tiered.tiers()).containsExactly(
        new TierView(0, 1000L, 0, 0),
        new TierView(1000, 10000L, 1000, 0),
        new TierView(10000, null, 500, 0));

    assertThat(catalog.meter("api_calls").aggregation()).isEqualTo(Aggregation.SUM);
    assertThat(catalog.findMeter("no_such_meter")).isEmpty();
    assertThat(catalog.latest(plan).id()).isEqualTo(v1);
  }

  @Test
  void correctionOfLockedVersionIsWhatBillingUses() {
    catalog.lock(v1);
    assertThat(catalog.version(v1).locked()).isTrue();

    var r = api.post("admin", "/v1/plans/" + plan + "/versions/1/corrections",
        "{\"prices\": " + CORRECTED_PRICES + "}");
    assertThat(r.status()).as(r.raw()).isEqualTo(201);
    long v2 = r.json().path("id").asLong();
    assertThat(r.json().path("version").asInt()).isEqualTo(2);

    assertThat(catalog.version(v1).correctedById()).isEqualTo(v2);
    var billing = catalog.effectiveForBilling(v1);
    assertThat(billing.version()).isEqualTo(2);
    assertThat(billing.prices().get(0).amountMicros()).isEqualTo(39_000_000L);
    assertThat(billing.effectiveFrom()).isEqualTo(catalog.version(v1).effectiveFrom());
    // the original stays exactly as it was
    assertThat(catalog.version(v1).prices().get(0).amountMicros()).isEqualTo(49_000_000L);
  }

  @Test
  void correctionsChainToTheLast() {
    catalog.lock(v1);
    api.post("admin", "/v1/plans/" + plan + "/versions/1/corrections", "{\"prices\": " + CORRECTED_PRICES + "}");
    catalog.lock(catalog.latest(plan).id());
    var r = api.post("admin", "/v1/plans/" + plan + "/versions/2/corrections",
        "{\"prices\": " + PRO_PRICES.replace("49000000", "29000000") + "}");
    assertThat(r.status()).as(r.raw()).isEqualTo(201);

    var billing = catalog.effectiveForBilling(v1);
    assertThat(billing.version()).isEqualTo(3);
    assertThat(billing.prices().get(0).amountMicros()).isEqualTo(29_000_000L);
  }

  @Test
  void correctionOfUnlockedVersionIs409() {
    var r = api.post("admin", "/v1/plans/" + plan + "/versions/1/corrections", "{\"prices\": " + CORRECTED_PRICES + "}");
    assertThat(r.status()).isEqualTo(409);
    assertThat(r.code()).isEqualTo("version_not_locked");
  }

  @Test
  void versionCanBeCorrectedOnlyOnce() {
    catalog.lock(v1);
    api.post("admin", "/v1/plans/" + plan + "/versions/1/corrections", "{\"prices\": " + CORRECTED_PRICES + "}");
    var again = api.post("admin", "/v1/plans/" + plan + "/versions/1/corrections", "{\"prices\": " + CORRECTED_PRICES + "}");
    assertThat(again.status()).isEqualTo(409);
    assertThat(again.code()).isEqualTo("version_already_corrected");
  }

  @Test
  void latestIsTheNewestEffectiveVersionThatIsNotCorrected() {
    long v2 = CatalogFixtures.createVersion(api, plan, "2027-01-01T00:00:00Z", PRO_PRICES);
    catalog.lock(v1);
    // correction of v1 becomes version 3, effective from v1's date: it must not shadow v2
    api.post("admin", "/v1/plans/" + plan + "/versions/1/corrections", "{\"prices\": " + CORRECTED_PRICES + "}");
    assertThat(catalog.latest(plan).id()).isEqualTo(v2);
  }

  @Test
  void versionEffectiveAtPicksTheVersionInForceAtThatInstant() {
    long v2 = CatalogFixtures.createVersion(api, plan, "2027-01-01T00:00:00Z", PRO_PRICES);
    assertThat(catalog.versionEffectiveAt(plan, Instant.parse("2026-12-15T00:00:00Z"))).map(PlanVersionView::id).contains(v1);
    assertThat(catalog.versionEffectiveAt(plan, Instant.parse("2027-01-01T00:00:00Z"))).map(PlanVersionView::id).contains(v2);
    assertThat(catalog.versionEffectiveAt(plan, Instant.parse("2026-11-30T23:59:59Z"))).isEmpty();
    // once v1 is corrected, a new subscription in v1's time gets the correction directly
    catalog.lock(v1);
    var correction = api.post("admin", "/v1/plans/" + plan + "/versions/1/corrections", "{\"prices\": " + CORRECTED_PRICES + "}");
    long v3 = correction.json().path("id").asLong();
    assertThat(catalog.versionEffectiveAt(plan, Instant.parse("2026-12-15T00:00:00Z"))).map(PlanVersionView::id).contains(v3);
    assertThat(catalog.versionEffectiveAt(plan, Instant.parse("2027-01-15T00:00:00Z"))).map(PlanVersionView::id).contains(v2);
  }

  @Test
  void viewerCannotChangeTheCatalog() {
    assertThat(api.post("viewer", "/v1/plans", "{\"code\": \"x\", \"name\": \"X\"}").status()).isEqualTo(403);
    assertThat(api.post("viewer", "/v1/meters", "{\"code\": \"x\", \"unit\": \"u\", \"aggregation\": \"SUM\"}").status())
        .isEqualTo(403);
  }
}
