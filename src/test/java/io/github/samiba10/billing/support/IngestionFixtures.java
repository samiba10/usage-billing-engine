package io.github.samiba10.billing.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

public final class IngestionFixtures {

  public static final String API_KEY = "test-ingestion-key";

  private IngestionFixtures() {}

  /** Creates a customer with a fresh external ref and returns that ref. */
  public static String newCustomer(Api api) {
    String ref = "cust-" + UUID.randomUUID();
    var r = api.post("admin", "/v1/customers", "{\"externalRef\": \"" + ref + "\", \"name\": \"Test\"}");
    assertThat(r.status()).as(r.raw()).isEqualTo(201);
    return ref;
  }
}
