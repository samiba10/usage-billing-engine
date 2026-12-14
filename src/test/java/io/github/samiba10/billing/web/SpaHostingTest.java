package io.github.samiba10.billing.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.PostgresTestConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** The dashboard is served by the app: a refreshed deep link must load the SPA, not a Spring 404. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfig.class)
class SpaHostingTest {

  @LocalServerPort int port;

  private final HttpClient http = HttpClient.newHttpClient();

  private HttpResponse<String> get(String path) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void deepLinksServeTheSpa() throws Exception {
    for (String path : new String[] {"/", "/login", "/customers/42", "/invoices/INV-000003"}) {
      var response = get(path);
      assertThat(response.statusCode()).as(path).isEqualTo(200);
      assertThat(response.headers().firstValue("Content-Type")).as(path)
          .hasValueSatisfying(type -> assertThat(type).startsWith("text/html"));
      assertThat(response.body()).as(path).contains("<div id=\"root\">");
    }

    var unknownApi = new Api(port).get("admin", "/v1/nope");
    assertThat(unknownApi.status()).isEqualTo(404);
    assertThat(unknownApi.raw()).doesNotContain("<div id=\"root\">");

    assertThat(get("/assets/missing.js").statusCode()).isEqualTo(404);
  }
}
