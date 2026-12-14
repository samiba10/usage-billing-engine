package io.github.samiba10.billing.ingestion.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.IngestionFixtures;
import io.github.samiba10.billing.support.PostgresTestConfig;
import io.github.samiba10.billing.support.TestClockConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "billing.ingestion.api-key=" + IngestionFixtures.API_KEY)
@Import({PostgresTestConfig.class, TestClockConfig.class})
class EventsControllerTest {

  private static final String AT = "2027-01-15T11:00:00Z";

  @LocalServerPort int port;

  private final HttpClient http = HttpClient.newHttpClient();
  private String customer;

  @BeforeEach
  void setUp() {
    var api = new Api(port);
    CatalogFixtures.ensureApiCallsMeter(api);
    customer = IngestionFixtures.newCustomer(api);
  }

  private record Response(int status, String body) {
    String json(String field) {
      return JsonMapper.builder().build().readTree(body).path(field).asString();
    }
  }

  private Response post(String path, String apiKey, String json) throws Exception {
    var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(json));
    if (apiKey != null) {
      builder.header("X-Api-Key", apiKey);
    }
    var r = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    return new Response(r.statusCode(), r.body());
  }

  private String event(String id, long quantity) {
    return "{\"eventId\": \"" + id + "\", \"customerRef\": \"" + customer + "\", \"meterCode\": \"api_calls\", "
        + "\"quantity\": " + quantity + ", \"occurredAt\": \"" + AT + "\"}";
  }

  @Test
  void batchReturnsOneResultPerEventInOrder() throws Exception {
    var r = post("/v1/events", IngestionFixtures.API_KEY,
        "{\"events\": [" + event("a", 1) + ", " + event("b", -1) + ", " + event("a", 1) + "]}");
    assertThat(r.status()).as(r.body()).isEqualTo(200);
    assertThat(r.body()).containsSubsequence(
        "\"eventId\":\"a\"", "\"ACCEPTED\"", "\"eventId\":\"b\"", "\"REJECTED\"", "\"negative_quantity\"",
        "\"eventId\":\"a\"", "\"DUPLICATE\"");
  }

  @Test
  void missingOrWrongApiKeyIs401() throws Exception {
    var missing = post("/v1/events", null, "{\"events\": [" + event("k", 1) + "]}");
    assertThat(missing.status()).isEqualTo(401);
    assertThat(missing.json("code")).isEqualTo("invalid_api_key");
    assertThat(post("/v1/events", "wrong", "{\"events\": [" + event("k", 1) + "]}").status()).isEqualTo(401);
    assertThat(post("/v1/events/one", null, event("k", 1)).status()).isEqualTo(401);
  }

  @Test
  void batchSizeMustBeOneToOneThousand() throws Exception {
    String tooMany = IntStream.range(0, 1001).mapToObj(i -> event("big-" + i, 1)).collect(Collectors.joining(","));
    var r = post("/v1/events", IngestionFixtures.API_KEY, "{\"events\": [" + tooMany + "]}");
    assertThat(r.status()).isEqualTo(400);
    assertThat(r.json("code")).isEqualTo("batch_size");
    assertThat(post("/v1/events", IngestionFixtures.API_KEY, "{\"events\": []}").json("code")).isEqualTo("batch_size");

    String exactly = IntStream.range(0, 1000).mapToObj(i -> event("max-" + i, 1)).collect(Collectors.joining(","));
    assertThat(post("/v1/events", IngestionFixtures.API_KEY, "{\"events\": [" + exactly + "]}").status()).isEqualTo(200);
  }

  @Test
  void singleEventMapsStatusToHttp() throws Exception {
    assertThat(post("/v1/events/one", IngestionFixtures.API_KEY, event("s", 3)).status()).isEqualTo(202);
    var duplicate = post("/v1/events/one", IngestionFixtures.API_KEY, event("s", 3));
    assertThat(duplicate.status()).isEqualTo(202);
    assertThat(duplicate.json("status")).isEqualTo("DUPLICATE");
    var conflict = post("/v1/events/one", IngestionFixtures.API_KEY, event("s", 4));
    assertThat(conflict.status()).isEqualTo(409);
    assertThat(conflict.json("status")).isEqualTo("CONFLICT");
    var rejected = post("/v1/events/one", IngestionFixtures.API_KEY, event("r", -5));
    assertThat(rejected.status()).isEqualTo(422);
    assertThat(rejected.json("reason")).isEqualTo("negative_quantity");
  }

  @Test
  void missingFieldIs400() throws Exception {
    var r = post("/v1/events/one", IngestionFixtures.API_KEY,
        "{\"eventId\": \"m\", \"customerRef\": \"" + customer + "\", \"meterCode\": \"api_calls\", \"occurredAt\": \"" + AT + "\"}");
    assertThat(r.status()).isEqualTo(400);
    assertThat(r.json("code")).isEqualTo("validation_failed");
  }
}
