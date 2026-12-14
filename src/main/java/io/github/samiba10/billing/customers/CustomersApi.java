package io.github.samiba10.billing.customers;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** What other modules may ask about customers and subscriptions. Unknown ids throw a 404 {@code DomainException}. */
public interface CustomersApi {

  SubscriptionView subscription(long id);

  /** Segments of the subscription that overlap {@code [from, to)}, in time order. */
  List<SegmentView> segmentsOverlapping(long subscriptionId, Instant from, Instant to);

  /** Segments on the plan version: still-open ones first, then the newest; empty for an unknown version. */
  List<SegmentView> segmentsUsingVersion(long planVersionId);

  Optional<Long> customerIdByExternalRef(String ref);

  boolean customerExists(long id);

  /** The customer's segment whose {@code [from, to)} contains {@code at}, if any. */
  Optional<SegmentView> activeSegmentAt(long customerId, Instant at);
}
