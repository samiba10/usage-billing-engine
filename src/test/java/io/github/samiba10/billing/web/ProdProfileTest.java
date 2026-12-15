package io.github.samiba10.billing.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.samiba10.billing.BillingApplication;
import io.github.samiba10.billing.support.PostgresTestConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The {@code prod} profile takes every secret from the environment and refuses to start without one. */
class ProdProfileTest {

  private static final String ADMIN_PASSWORD = "prod-admin-password";
  private static final String VIEWER_PASSWORD = "prod-viewer-password";
  private static final String API_KEY = "prod-ingestion-key-0123456789";

  /** A complete prod environment; the database comes from Testcontainers, so DB_* only need to be present. */
  private static Map<String, Object> complete() {
    var encoder = new BCryptPasswordEncoder();
    var env = new HashMap<String, Object>();
    env.put("DB_URL", "jdbc:postgresql://db.invalid:5432/billing");
    env.put("DB_USER", "billing");
    env.put("DB_PASSWORD", "secret");
    env.put("ADMIN_PASSWORD_HASH", encoder.encode(ADMIN_PASSWORD));
    env.put("VIEWER_PASSWORD_HASH", encoder.encode(VIEWER_PASSWORD));
    env.put("INGESTION_API_KEY", API_KEY);
    return env;
  }

  @Nested
  @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
  @ActiveProfiles("prod")
  @Import(PostgresTestConfig.class)
  class WithEveryVariable {

    @DynamicPropertySource
    static void environment(DynamicPropertyRegistry registry) {
      complete().forEach((name, value) -> registry.add(name, () -> value));
    }

    @LocalServerPort int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private int status(String method, String path, String header, String value) throws Exception {
      var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
          .header(header, value)
          .header("Content-Type", "application/json")
          .method(method, HttpRequest.BodyPublishers.ofString("[]"))
          .build();
      return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private static String basic(String user, String password) {
      return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void usersComeFromThePasswordHashes() throws Exception {
      // 404: past security, no such endpoint
      assertThat(status("POST", "/v1/anything", "Authorization", basic("admin", ADMIN_PASSWORD))).isEqualTo(404);
      assertThat(status("GET", "/v1/anything", "Authorization", basic("viewer", VIEWER_PASSWORD))).isEqualTo(404);
      assertThat(status("POST", "/v1/anything", "Authorization", basic("viewer", VIEWER_PASSWORD))).isEqualTo(403);
    }

    @Test
    void devPasswordsDoNotWork() throws Exception {
      assertThat(status("GET", "/v1/anything", "Authorization", basic("admin", "admin-dev-password"))).isEqualTo(401);
      assertThat(status("GET", "/v1/anything", "Authorization", basic("viewer", "viewer-dev-password"))).isEqualTo(401);
    }

    @Test
    void ingestionTakesOnlyTheConfiguredKey() throws Exception {
      assertThat(status("POST", "/v1/events", "X-Api-Key", "dev-ingestion-key")).isEqualTo(401);
      // past the key check: an empty batch is a 400
      assertThat(status("POST", "/v1/events", "X-Api-Key", API_KEY)).isEqualTo(400);
    }
  }

  private static void start(Map<String, Object> env) {
    env.put("server.port", "0");
    new SpringApplicationBuilder(BillingApplication.class).profiles("prod").properties(env).run().close();
  }

  @Test
  void refusesToStartWithoutAPasswordHash() {
    var env = complete();
    env.remove("ADMIN_PASSWORD_HASH");
    assertThatThrownBy(() -> start(env))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("ADMIN_PASSWORD_HASH")
        .hasMessageNotContaining("VIEWER_PASSWORD_HASH");
  }

  @Test
  void namesEveryMissingVariable() {
    var env = new HashMap<String, Object>();
    assertThatThrownBy(() -> start(env))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContainingAll("DB_URL", "DB_USER", "DB_PASSWORD", "ADMIN_PASSWORD_HASH", "VIEWER_PASSWORD_HASH",
            "INGESTION_API_KEY");
  }

  @Test
  void refusesTheDevIngestionKey() {
    var env = complete();
    env.put("INGESTION_API_KEY", "dev-ingestion-key");
    assertThatThrownBy(() -> start(env)).isInstanceOf(IllegalStateException.class).hasMessageContaining("INGESTION_API_KEY");
  }

  @Test
  void refusesAPlainPasswordInPlaceOfAHash() {
    var env = complete();
    env.put("VIEWER_PASSWORD_HASH", "viewer-password");
    assertThatThrownBy(() -> start(env))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("VIEWER_PASSWORD_HASH")
        .hasMessageContaining("BCrypt");
  }
}
