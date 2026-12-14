package io.github.samiba10.billing.catalog.internal;

import io.github.samiba10.billing.catalog.PlanVersionView;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A plan version: created whole, never edited. The only changes are {@link #lock()} and, once locked,
 * {@link #correctedBy(long)} - the link to the version that corrects it.
 */
@Entity
@Table(name = "plan_versions")
class PlanVersionEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "plan_id", updatable = false)
  private PlanEntity plan;

  private int version;
  private Instant effectiveFrom;
  private boolean locked;
  private Long correctsId;
  private Long correctedById;
  private Instant createdAt;

  @OneToMany(cascade = CascadeType.ALL)
  @JoinColumn(name = "plan_version_id", nullable = false, updatable = false)
  @OrderBy("position")
  private List<PriceEntity> prices = new ArrayList<>();

  protected PlanVersionEntity() {}

  PlanVersionEntity(PlanEntity plan, int version, Instant effectiveFrom, Long correctsId, List<PriceEntity> prices, Instant createdAt) {
    this.plan = plan;
    this.version = version;
    this.effectiveFrom = effectiveFrom;
    this.correctsId = correctsId;
    this.prices = new ArrayList<>(prices);
    this.createdAt = createdAt;
  }

  Long id() {
    return id;
  }

  int version() {
    return version;
  }

  Instant effectiveFrom() {
    return effectiveFrom;
  }

  boolean isLocked() {
    return locked;
  }

  Long correctedById() {
    return correctedById;
  }

  void lock() {
    locked = true;
  }

  void correctedBy(long correctionId) {
    if (!locked) {
      throw new IllegalStateException("only a locked version is corrected");
    }
    correctedById = correctionId;
  }

  PlanVersionView view() {
    return new PlanVersionView(id, plan.code(), version, effectiveFrom, locked, correctedById,
        prices.stream().map(PriceEntity::view).toList());
  }
}
