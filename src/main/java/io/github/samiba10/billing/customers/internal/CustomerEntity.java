package io.github.samiba10.billing.customers.internal;

import io.github.samiba10.billing.customers.CustomerView;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "customers")
class CustomerEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  private String externalRef;
  private String name;
  private Instant createdAt;

  protected CustomerEntity() {}

  CustomerEntity(String externalRef, String name, Instant createdAt) {
    this.externalRef = externalRef;
    this.name = name;
    this.createdAt = createdAt;
  }

  Long id() {
    return id;
  }

  CustomerView view() {
    return new CustomerView(id, externalRef, name);
  }
}
