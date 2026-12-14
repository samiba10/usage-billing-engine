package io.github.samiba10.billing.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

/** Builds the `pro` plan used across tests: FLAT $49 + TIERED api_calls [0,1000)@0, [1000,10000)@1000, [10000,inf)@500 micros. */
public final class CatalogFixtures {

  public static final String PRO_PRICES = """
      [
        {"type": "FLAT", "amountMicros": 49000000},
        {"type": "TIERED", "meterCode": "api_calls", "tiers": [
          {"fromQty": 0,     "toQty": 1000,  "unitPriceMicros": 0},
          {"fromQty": 1000,  "toQty": 10000, "unitPriceMicros": 1000},
          {"fromQty": 10000, "toQty": null,  "unitPriceMicros": 500}
        ]}
      ]""";

  private CatalogFixtures() {}

  /** Creates meter api_calls (SUM) unless it exists. */
  public static void ensureApiCallsMeter(Api api) {
    var r = api.post("admin", "/v1/meters", """
        {"code": "api_calls", "unit": "call", "aggregation": "SUM"}""");
    assertThat(r.status()).isIn(201, 409);
  }

  /** A plan code no other test uses, e.g. {@code pro-3f2a9c1e}. */
  public static String uniquePlanCode(String prefix) {
    return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
  }

  public static void createPlan(Api api, String code) {
    var r = api.post("admin", "/v1/plans", "{\"code\": \"" + code + "\", \"name\": \"Pro\"}");
    assertThat(r.status()).isEqualTo(201);
  }

  /** Creates the next version with the given prices; returns its id. */
  public static long createVersion(Api api, String planCode, String effectiveFrom, String pricesJson) {
    var r = api.post("admin", "/v1/plans/" + planCode + "/versions",
        "{\"effectiveFrom\": \"" + effectiveFrom + "\", \"prices\": " + pricesJson + "}");
    assertThat(r.status()).as(r.raw()).isEqualTo(201);
    return r.json().path("id").asLong();
  }
}
