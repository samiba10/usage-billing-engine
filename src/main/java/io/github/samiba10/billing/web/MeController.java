package io.github.samiba10.billing.web;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Who is signed in: the dashboard's login check and the source of its role (which controls to show). */
@RestController
class MeController {

  /** {@code role} is {@code ADMIN} or {@code VIEWER}. */
  public record Me(String username, String role) {}

  @Operation(summary = "The signed-in user and role")
  @GetMapping("/v1/me")
  Me me(Authentication authentication) {
    String role = authentication.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority)
        .filter(a -> a.startsWith("ROLE_"))
        .map(a -> a.substring("ROLE_".length()))
        .findFirst()
        .orElseThrow();
    return new Me(authentication.getName(), role);
  }
}
