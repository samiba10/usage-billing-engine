package io.github.samiba10.billing.catalog.internal;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "plans")
class PlanEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  private String code;
  private String name;
  private Instant createdAt;

  protected PlanEntity() {}

  PlanEntity(String code, String name, Instant createdAt) {
    this.code = code;
    this.name = name;
    this.createdAt = createdAt;
  }

  Long id() {
    return id;
  }

  String code() {
    return code;
  }

  String name() {
    return name;
  }
}
