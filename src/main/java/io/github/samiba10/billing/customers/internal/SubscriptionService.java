package io.github.samiba10.billing.customers.internal;

import io.github.samiba10.billing.catalog.CatalogApi;
import io.github.samiba10.billing.catalog.PlanVersionView;
import io.github.samiba10.billing.customers.BillingCalendar;
import io.github.samiba10.billing.customers.CustomerView;
import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.customers.OpenPeriodLookup;
import io.github.samiba10.billing.customers.PlanChanged;
import io.github.samiba10.billing.customers.SegmentView;
import io.github.samiba10.billing.customers.SubscriptionCancelled;
import io.github.samiba10.billing.customers.SubscriptionStarted;
import io.github.samiba10.billing.customers.SubscriptionView;
import io.github.samiba10.billing.shared.DomainException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Customers, subscriptions and their segments. Events are published inside the same transaction. */
@Service
@Transactional
class SubscriptionService implements CustomersApi {

  private final CustomerRepository customers;
  private final SubscriptionRepository subscriptions;
  private final SegmentRepository segments;
  private final CatalogApi catalog;
  private final ObjectProvider<OpenPeriodLookup> openPeriods;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  SubscriptionService(CustomerRepository customers, SubscriptionRepository subscriptions, SegmentRepository segments,
      CatalogApi catalog, ObjectProvider<OpenPeriodLookup> openPeriods, ApplicationEventPublisher events, Clock clock) {
    this.customers = customers;
    this.subscriptions = subscriptions;
    this.segments = segments;
    this.catalog = catalog;
    this.openPeriods = openPeriods;
    this.events = events;
    this.clock = clock;
  }

  // ---- commands ----

  CustomerView createCustomer(String externalRef, String name) {
    if (customers.existsByExternalRef(externalRef)) {
      throw new DomainException("customer_exists", 409, "Customer " + externalRef + " already exists");
    }
    return customers.save(new CustomerEntity(externalRef, name, Instant.now(clock))).view();
  }

  /** Starts a subscription on the plan version in force at {@code startAt} and locks that version. */
  SubscriptionView subscribe(long customerId, String planCode, Instant startAt) {
    customers.lockById(customerId).orElseThrow(() -> customerNotFound(customerId));
    if (subscriptions.activeAt(customerId, startAt)) {
      throw new DomainException("subscription_exists", 409,
          "Customer " + customerId + " already has a subscription running at " + startAt);
    }
    PlanVersionView version = versionInEffect(planCode, startAt);
    int anchorDay = BillingCalendar.anchorDayOf(startAt);
    var subscription = subscriptions.saveAndFlush(
        new SubscriptionEntity(customerId, anchorDay, startAt, version.id(), Instant.now(clock)));
    catalog.lock(version.id());
    events.publishEvent(new SubscriptionStarted(subscription.id(), customerId, startAt, anchorDay));
    return subscription.view();
  }

  /** Closes the open segment at {@code at} and opens one on the plan's version in force at {@code at}. */
  SubscriptionView changePlan(long subscriptionId, String planCode, Instant at) {
    var subscription = lockRunning(subscriptionId);
    var current = subscription.current();
    checkChangeTime(subscription, current, at);
    PlanVersionView version = versionInEffect(planCode, at);
    if (version.id() == current.planVersionId()) {
      throw new DomainException("same_plan_version", 422, "The subscription is already on plan version " + version.id());
    }
    current.close(at);
    subscriptions.flush();
    var next = subscription.openSegment(version.id(), at);
    subscriptions.flush(); // cascades persist to the new segment, which gets its id
    catalog.lock(version.id());
    events.publishEvent(new PlanChanged(subscriptionId, current.id(), next.id(), at));
    return subscription.view();
  }

  /** Closes the open segment at {@code at}; the final period is billed after the grace window. */
  SubscriptionView cancel(long subscriptionId, Instant at) {
    var subscription = lockRunning(subscriptionId);
    checkChangeTime(subscription, subscription.current(), at);
    subscription.cancel(at);
    events.publishEvent(new SubscriptionCancelled(subscriptionId, at));
    return subscription.view();
  }

  @Transactional(readOnly = true)
  List<CustomerView> listCustomers() {
    return customers.findAllByOrderById().stream().map(CustomerEntity::view).toList();
  }

  @Transactional(readOnly = true)
  CustomerView customer(long id) {
    return customers.findById(id).orElseThrow(() -> customerNotFound(id)).view();
  }

  @Transactional(readOnly = true)
  List<SubscriptionView> subscriptionsOf(long customerId) {
    return subscriptions.findByCustomerIdOrderByStartedAt(customerId).stream().map(SubscriptionEntity::view).toList();
  }

  private SubscriptionEntity lockRunning(long subscriptionId) {
    var subscription = subscriptions.lockById(subscriptionId)
        .orElseThrow(() -> new DomainException("subscription_not_found", 404, "No subscription " + subscriptionId));
    if (subscription.cancelledAt() != null) {
      throw new DomainException("subscription_cancelled", 409,
          "Subscription " + subscriptionId + " was cancelled at " + subscription.cancelledAt());
    }
    return subscription;
  }

  private void checkChangeTime(SubscriptionEntity subscription, SegmentEntity current, Instant at) {
    if (!at.isAfter(current.fromAt())) {
      throw new DomainException("invalid_change_time", 422,
          "The change must be after the current segment starts (" + current.fromAt() + ")");
    }
    Optional<Instant> openStart = Optional.ofNullable(openPeriods.getIfAvailable())
        .flatMap(lookup -> lookup.openPeriodStart(subscription.id()));
    if (openStart.isPresent() && at.isBefore(openStart.get())) {
      throw new DomainException("change_in_closed_period", 422,
          "The change would rewrite an invoiced period; the open period starts at " + openStart.get());
    }
  }

  private PlanVersionView versionInEffect(String planCode, Instant at) {
    return catalog.versionEffectiveAt(planCode, at).orElseThrow(() -> new DomainException("no_version_in_effect", 422,
        "Plan " + planCode + " has no version in effect at " + at));
  }

  private static DomainException customerNotFound(long id) {
    return new DomainException("customer_not_found", 404, "No customer " + id);
  }

  // ---- CustomersApi ----

  @Override
  @Transactional(readOnly = true)
  public SubscriptionView subscription(long id) {
    return subscriptions.findById(id)
        .orElseThrow(() -> new DomainException("subscription_not_found", 404, "No subscription " + id))
        .view();
  }

  @Override
  @Transactional(readOnly = true)
  public List<SegmentView> segmentsOverlapping(long subscriptionId, Instant from, Instant to) {
    return segments.overlapping(subscriptionId, from, to).stream().map(g -> g.view(subscriptionId)).toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<SegmentView> segmentsUsingVersion(long planVersionId) {
    return segments.usingVersion(planVersionId).stream().map(g -> g.view(g.subscriptionId())).toList();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Long> customerIdByExternalRef(String ref) {
    return customers.idByExternalRef(ref);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean customerExists(long id) {
    return customers.existsById(id);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<SegmentView> activeSegmentAt(long customerId, Instant at) {
    return segments.activeAt(customerId, at).map(g -> g.view(subscriptionIdOf(g)));
  }

  private long subscriptionIdOf(SegmentEntity segment) {
    return segments.findSubscriptionId(segment.id());
  }
}
