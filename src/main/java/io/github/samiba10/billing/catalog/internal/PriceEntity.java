package io.github.samiba10.billing.catalog.internal;

import io.github.samiba10.billing.catalog.PriceType;
import io.github.samiba10.billing.catalog.PriceView;
import jakarta.persistence.*;
import java.util.ArrayList;
import java.util.List;

/** A price of one plan version. No setters: versions are created whole and never edited. */
@Entity
@Table(name = "prices")
class PriceEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  private int position;

  @Enumerated(EnumType.STRING)
  private PriceType type;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "meter_id", updatable = false)
  private MeterEntity meter;

  private long amountMicros;
  private long packageSize;

  @ElementCollection
  @CollectionTable(name = "price_tiers", joinColumns = @JoinColumn(name = "price_id"))
  @OrderColumn(name = "position")
  private List<TierEmbeddable> tiers = new ArrayList<>();

  protected PriceEntity() {}

  PriceEntity(int position, PriceType type, MeterEntity meter, long amountMicros, long packageSize, List<TierEmbeddable> tiers) {
    this.position = position;
    this.type = type;
    this.meter = meter;
    this.amountMicros = amountMicros;
    this.packageSize = packageSize;
    this.tiers = new ArrayList<>(tiers);
  }

  PriceView view() {
    return new PriceView(id, type, meter == null ? null : meter.code(), amountMicros, packageSize,
        tiers.stream().map(TierEmbeddable::view).toList());
  }
}
