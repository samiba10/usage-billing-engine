package io.github.samiba10.billing.web;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Dashboard users from {@code billing.users}: username, BCrypt hash, role ({@code ADMIN} or {@code VIEWER}). */
@ConfigurationProperties("billing")
public record BillingUsers(List<User> users) {

  public BillingUsers {
    users = users == null ? List.of() : List.copyOf(users);
  }

  public record User(String username, String passwordHash, String role) {}
}
