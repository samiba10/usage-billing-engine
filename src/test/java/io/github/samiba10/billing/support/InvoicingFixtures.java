package io.github.samiba10.billing.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

/** Customers, plans and subscriptions for invoicing scenarios, created through the REST API. */
public final class InvoicingFixtures {

  /** `basic`: FLAT $19 + TIERED api_calls [0,500)@0, [500,inf)@2000 micros. */
  public static final String BASIC_PRICES = """
      [
        {"type": "FLAT", "amountMicros": 19000000},
        {"type": "TIERED", "meterCode": "api_calls", "tiers": [
          {"fromQty": 0,   "toQty": 500,  "unitPriceMicros": 0},
          {"fromQty": 500, "toQty": null, "unitPriceMicros": 2000}
        ]}
      ]""";

  /** Versions start before every scenario's subscription. */
  public static final String VERSION_FROM = "2026-12-01T00:00:00Z";

  private InvoicingFixtures() {}

  public record Customer(long id, String ref) {}

  public static Customer newCustomer(Api api) {
    String ref = "cust-" + UUID.randomUUID();
    var r = api.post("admin", "/v1/customers", "{\"externalRef\": \"" + ref + "\", \"name\": \"Test\"}");
    assertThat(r.status()).as(r.raw()).isEqualTo(201);
    return new Customer(r.json().path("id").asLong(), ref);
  }

  /** A fresh plan (unique code) with one version holding {@code pricesJson}; returns the code. */
  public static String newPlan(Api api, String prefix, String pricesJson) {
    CatalogFixtures.ensureApiCallsMeter(api);
    String code = CatalogFixtures.uniquePlanCode(prefix);
    CatalogFixtures.createPlan(api, code);
    CatalogFixtures.createVersion(api, code, VERSION_FROM, pricesJson);
    return code;
  }

  /** Subscribes the customer; returns the subscription id. */
  public static long subscribe(Api api, long customerId, String planCode, String startAt) {
    var r = api.post("admin", "/v1/customers/" + customerId + "/subscriptions",
        "{\"planCode\": \"" + planCode + "\", \"startAt\": \"" + startAt + "\"}");
    assertThat(r.status()).as(r.raw()).isEqualTo(201);
    return r.json().path("id").asLong();
  }

  public static void changePlan(Api api, long subscriptionId, String planCode, String at) {
    var r = api.post("admin", "/v1/subscriptions/" + subscriptionId + "/plan-changes",
        "{\"planCode\": \"" + planCode + "\", \"effectiveAt\": \"" + at + "\"}");
    assertThat(r.status()).as(r.raw()).isEqualTo(200);
  }

  public static void cancel(Api api, long subscriptionId, String at) {
    var r = api.post("admin", "/v1/subscriptions/" + subscriptionId + "/cancel", "{\"at\": \"" + at + "\"}");
    assertThat(r.status()).as(r.raw()).isEqualTo(200);
  }
}
