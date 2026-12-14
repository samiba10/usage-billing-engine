package io.github.samiba10.billing.customers.internal;

import io.github.samiba10.billing.customers.SegmentView;
import jakarta.persistence.*;
import java.time.Instant;

/** {@code [fromAt, toAt)} of a subscription on one plan version; only {@link #close} changes it. */
@Entity
@Table(name = "subscription_segments")
class SegmentEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  /** Read-only mirror of the join column owned by {@link SubscriptionEntity#segments}. */
  @Column(name = "subscription_id", insertable = false, updatable = false)
  private Long subscriptionId;

  private long planVersionId;
  private Instant fromAt;
  private Instant toAt;

  protected SegmentEntity() {}

  SegmentEntity(long planVersionId, Instant fromAt) {
    this.planVersionId = planVersionId;
    this.fromAt = fromAt;
  }

  Long subscriptionId() {
    return subscriptionId;
  }

  Long id() {
    return id;
  }

  long planVersionId() {
    return planVersionId;
  }

  Instant fromAt() {
    return fromAt;
  }

  Instant toAt() {
    return toAt;
  }

  void close(Instant at) {
    if (toAt != null || !at.isAfter(fromAt)) {
      throw new IllegalStateException("segment " + id + " cannot close at " + at);
    }
    toAt = at;
  }

  SegmentView view(long subscriptionId) {
    return new SegmentView(id, subscriptionId, planVersionId, fromAt, toAt);
  }
}
