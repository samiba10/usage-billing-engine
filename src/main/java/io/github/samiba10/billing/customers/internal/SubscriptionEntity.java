package io.github.samiba10.billing.customers.internal;

import io.github.samiba10.billing.customers.SubscriptionView;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "subscriptions")
class SubscriptionEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  private long customerId;
  private int anchorDay;
  private Instant startedAt;
  private Instant cancelledAt;
  private Instant createdAt;

  @OneToMany(cascade = CascadeType.ALL)
  @JoinColumn(name = "subscription_id", nullable = false, updatable = false)
  @OrderBy("fromAt")
  private List<SegmentEntity> segments = new ArrayList<>();

  protected SubscriptionEntity() {}

  SubscriptionEntity(long customerId, int anchorDay, Instant startedAt, long planVersionId, Instant createdAt) {
    this.customerId = customerId;
    this.anchorDay = anchorDay;
    this.startedAt = startedAt;
    this.createdAt = createdAt;
    this.segments.add(new SegmentEntity(planVersionId, startedAt));
  }

  Long id() {
    return id;
  }

  Instant cancelledAt() {
    return cancelledAt;
  }

  /** The open segment: the last one. */
  SegmentEntity current() {
    return segments.get(segments.size() - 1);
  }

  /**
   * Opens the next segment. The caller closes {@link #current()} and flushes first: Hibernate inserts before it
   * updates, and the database allows only one open segment per subscription.
   */
  SegmentEntity openSegment(long planVersionId, Instant at) {
    if (current().toAt() == null) {
      throw new IllegalStateException("close the current segment before opening the next one");
    }
    var next = new SegmentEntity(planVersionId, at);
    segments.add(next);
    return next;
  }

  void cancel(Instant at) {
    current().close(at);
    cancelledAt = at;
  }

  SubscriptionView view() {
    return new SubscriptionView(id, customerId, anchorDay, startedAt, cancelledAt,
        segments.stream().map(s -> s.view(id)).toList());
  }
}
