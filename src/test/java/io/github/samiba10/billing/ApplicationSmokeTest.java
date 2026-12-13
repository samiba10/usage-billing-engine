package io.github.samiba10.billing;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.support.PostgresTestConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfig.class)
class ApplicationSmokeTest {

  @LocalServerPort int port;

  private final HttpClient http = HttpClient.newHttpClient();

  private HttpResponse<String> get(String path) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void healthIsPublicAndUp() throws Exception {
    var response = get("/actuator/health");
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"status\":\"UP\"");
  }

  @Test
  void apiNeedsAuthentication() throws Exception {
    assertThat(get("/v1/anything").statusCode()).isEqualTo(401);
  }

  private HttpResponse<String> send(String method, String path, String user, String password)
      throws Exception {
    String basic =
        Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Authorization", "Basic " + basic)
            .method(method, HttpRequest.BodyPublishers.noBody())
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void viewerMayReadButNotWrite() throws Exception {
    // 404: past security, no such endpoint yet
    assertThat(send("GET", "/v1/anything", "viewer", "viewer-dev-password").statusCode()).isEqualTo(404);
    assertThat(send("POST", "/v1/anything", "viewer", "viewer-dev-password").statusCode()).isEqualTo(403);
  }

  @Test
  void adminMayWrite() throws Exception {
    assertThat(send("POST", "/v1/anything", "admin", "admin-dev-password").statusCode()).isEqualTo(404);
  }

  @Test
  void wrongPasswordIs401() throws Exception {
    assertThat(send("GET", "/v1/anything", "admin", "wrong").statusCode()).isEqualTo(401);
  }

  @Test
  void openApiDocsArePublic() throws Exception {
    assertThat(get("/v3/api-docs").statusCode()).isEqualTo(200);
  }
}
