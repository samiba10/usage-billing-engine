package io.github.samiba10.billing.ingestion.internal;

import io.github.samiba10.billing.shared.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code /v1/events/**} requires {@code X-Api-Key} equal to {@code billing.ingestion.api-key}; otherwise 401
 * {@code invalid_api_key}. A servlet filter of this module, so {@code web} needs no access to ingestion internals.
 */
class ApiKeyFilter extends OncePerRequestFilter {

  static final String HEADER = "X-Api-Key";

  private final byte[] expected;
  private final JsonMapper json;
  private final Clock clock;

  ApiKeyFilter(String apiKey, JsonMapper json, Clock clock) {
    if (apiKey == null || apiKey.isBlank()) {
      throw new IllegalStateException("billing.ingestion.api-key must be set");
    }
    this.expected = apiKey.getBytes(StandardCharsets.UTF_8);
    this.json = json;
    this.clock = clock;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String given = request.getHeader(HEADER);
    // constant-time comparison: no timing hint about how much of the key matched
    if (given != null && MessageDigest.isEqual(expected, given.getBytes(StandardCharsets.UTF_8))) {
      chain.doFilter(request, response);
      return;
    }
    response.setStatus(401);
    response.setContentType("application/json");
    json.writeValue(response.getOutputStream(),
        new ApiError("invalid_api_key", "Send the seller API key in the " + HEADER + " header", Instant.now(clock)));
  }

  @Configuration(proxyBeanMethods = false)
  static class Registration {

    @Bean
    FilterRegistrationBean<ApiKeyFilter> apiKeyFilter(IngestionProperties properties, JsonMapper json, Clock clock) {
      var registration = new FilterRegistrationBean<>(new ApiKeyFilter(properties.apiKey(), json, clock));
      registration.addUrlPatterns("/v1/events", "/v1/events/*");
      return registration;
    }
  }
}
