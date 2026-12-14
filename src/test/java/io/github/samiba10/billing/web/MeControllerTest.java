package io.github.samiba10.billing.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.support.Api;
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
class MeControllerTest {

  @LocalServerPort int port;

  private final HttpClient http = HttpClient.newHttpClient();

  @Test
  void adminAndViewerSeeTheirRole() {
    var api = new Api(port);

    var admin = api.get("admin", "/v1/me");
    assertThat(admin.status()).isEqualTo(200);
    assertThat(admin.json().path("username").asString()).isEqualTo("admin");
    assertThat(admin.json().path("role").asString()).isEqualTo("ADMIN");

    var viewer = api.get("viewer", "/v1/me");
    assertThat(viewer.status()).isEqualTo(200);
    assertThat(viewer.json().path("username").asString()).isEqualTo("viewer");
    assertThat(viewer.json().path("role").asString()).isEqualTo("VIEWER");

    assertThat(api.get(null, "/v1/me").status()).isEqualTo(401);
  }

  @Test
  void unauthorizedApiCallHasNoBasicChallenge() throws Exception {
    // The dashboard marks its calls as XHR: a wrong password must not pop the browser's login box.
    var fromDashboard = wrongPassword(true);
    assertThat(fromDashboard.statusCode()).isEqualTo(401);
    assertThat(fromDashboard.headers().firstValue("WWW-Authenticate")).isEmpty();

    // curl and Swagger UI still get the standard Basic challenge.
    var fromCurl = wrongPassword(false);
    assertThat(fromCurl.statusCode()).isEqualTo(401);
    assertThat(fromCurl.headers().firstValue("WWW-Authenticate")).hasValueSatisfying(
        value -> assertThat(value).startsWith("Basic"));
  }

  private HttpResponse<String> wrongPassword(boolean xhr) throws Exception {
    String token = Base64.getEncoder().encodeToString("admin:wrong".getBytes(StandardCharsets.UTF_8));
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/me"))
        .header("Authorization", "Basic " + token);
    if (xhr) {
      request.header("X-Requested-With", "XMLHttpRequest");
    }
    return http.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
  }
}
