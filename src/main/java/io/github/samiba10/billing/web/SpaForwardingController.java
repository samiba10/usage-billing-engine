package io.github.samiba10.billing.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Serves the dashboard for its client-side routes, so a refreshed deep link such as
 * {@code /customers/42} loads the SPA instead of a 404 (ADR-12). Paths with a dot (files) and the
 * server's own prefixes are left alone: an unknown {@code /v1} path stays a JSON 404 and a missing
 * {@code /assets} file stays a 404.
 */
@Controller
class SpaForwardingController {

  private static final String OWN = "(?!(?:v1|actuator|v3|swagger-ui|assets|error)$)[^.]*";

  @GetMapping({"/{path:" + OWN + "}", "/{path:" + OWN + "}/**"})
  String spa() {
    return "forward:/index.html";
  }
}
