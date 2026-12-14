package io.github.samiba10.billing.support;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Small HTTP client for integration tests. {@code user} is "admin", "viewer" or null (no auth). */
public final class Api {

  private static final Map<String, String> PASSWORDS =
      Map.of("admin", "admin-dev-password", "viewer", "viewer-dev-password");
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final HttpClient http = HttpClient.newHttpClient();
  private final String base;

  public Api(int port) {
    this.base = "http://localhost:" + port;
  }

  public record Result(int status, String raw) {
    public JsonNode json() {
      return JSON.readTree(raw);
    }

    public String code() {
      return json().path("code").asString();
    }
  }

  public Result get(String user, String path) {
    return send(user, "GET", path, null);
  }

  public Result post(String user, String path, String json) {
    return send(user, "POST", path, json);
  }

  public Result send(String user, String method, String path, String json) {
    var builder = HttpRequest.newBuilder(URI.create(base + path));
    if (user != null) {
      String token = Base64.getEncoder()
          .encodeToString((user + ":" + PASSWORDS.get(user)).getBytes(StandardCharsets.UTF_8));
      builder.header("Authorization", "Basic " + token);
    }
    if (json != null) {
      builder.header("Content-Type", "application/json");
      builder.method(method, HttpRequest.BodyPublishers.ofString(json));
    } else {
      builder.method(method, HttpRequest.BodyPublishers.noBody());
    }
    try {
      var response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
      return new Result(response.statusCode(), response.body());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
