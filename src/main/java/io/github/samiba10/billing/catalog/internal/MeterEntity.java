package io.github.samiba10.billing.catalog.internal;

import io.github.samiba10.billing.catalog.Aggregation;
import io.github.samiba10.billing.catalog.MeterView;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "meters")
class MeterEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  private String code;
  private String unit;

  @Enumerated(EnumType.STRING)
  private Aggregation aggregation;

  private Instant createdAt;

  protected MeterEntity() {}

  MeterEntity(String code, String unit, Aggregation aggregation, Instant createdAt) {
    this.code = code;
    this.unit = unit;
    this.aggregation = aggregation;
    this.createdAt = createdAt;
  }

  String code() {
    return code;
  }

  MeterView view() {
    return new MeterView(code, unit, aggregation);
  }
}
