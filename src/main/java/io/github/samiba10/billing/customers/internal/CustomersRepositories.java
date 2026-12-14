package io.github.samiba10.billing.customers.internal;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface CustomerRepository extends JpaRepository<CustomerEntity, Long> {

  boolean existsByExternalRef(String externalRef);

  @Query("select c.id from CustomerEntity c where c.externalRef = :ref")
  Optional<Long> idByExternalRef(String ref);

  /** Row lock on the customer: subscriptions of one customer are created one at a time. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select c from CustomerEntity c where c.id = :id")
  Optional<CustomerEntity> lockById(long id);

  List<CustomerEntity> findAllByOrderById();
}

interface SubscriptionRepository extends JpaRepository<SubscriptionEntity, Long> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select s from SubscriptionEntity s where s.id = :id")
  Optional<SubscriptionEntity> lockById(long id);

  List<SubscriptionEntity> findByCustomerIdOrderByStartedAt(long customerId);

  /** A subscription that is still running at {@code at} (not cancelled, or cancelled after it). */
  @Query("""
      select count(s) > 0 from SubscriptionEntity s
      where s.customerId = :customerId and (s.cancelledAt is null or s.cancelledAt > :at)""")
  boolean activeAt(long customerId, Instant at);
}

interface SegmentRepository extends JpaRepository<SegmentEntity, Long> {

  @Query("""
      select g from SegmentEntity g
      where g.subscriptionId = :subscriptionId and g.fromAt < :to and (g.toAt is null or g.toAt > :from)
      order by g.fromAt""")
  List<SegmentEntity> overlapping(long subscriptionId, Instant from, Instant to);

  @Query("""
      select g from SegmentEntity g
      where g.subscriptionId in (select s.id from SubscriptionEntity s where s.customerId = :customerId)
        and g.fromAt <= :at and (g.toAt is null or g.toAt > :at)""")
  Optional<SegmentEntity> activeAt(long customerId, Instant at);

  @Query("""
      select g from SegmentEntity g where g.planVersionId = :planVersionId
      order by case when g.toAt is null then 0 else 1 end, g.fromAt desc, g.id desc""")
  List<SegmentEntity> usingVersion(long planVersionId);

  @Query("select g.subscriptionId from SegmentEntity g where g.id = :segmentId")
  long findSubscriptionId(long segmentId);
}
