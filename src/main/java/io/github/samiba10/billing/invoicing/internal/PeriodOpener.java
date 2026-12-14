package io.github.samiba10.billing.invoicing.internal;

import io.github.samiba10.billing.customers.BillingCalendar;
import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.customers.SubscriptionCancelled;
import io.github.samiba10.billing.customers.SubscriptionStarted;
import io.github.samiba10.billing.customers.SubscriptionView;
import java.time.Instant;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Opens the first period of a subscription, each next one after a close, and cuts the last one at cancellation. */
@Component
class PeriodOpener {

  private final PeriodRepository periods;
  private final CustomersApi customers;

  PeriodOpener(PeriodRepository periods, CustomersApi customers) {
    this.periods = periods;
    this.customers = customers;
  }

  @ApplicationModuleListener
  void on(SubscriptionStarted event) {
    openFrom(customers.subscription(event.subscriptionId()), event.startedAt());
  }

  /** The open period now ends at the cancellation; if it would not have started yet, it goes. */
  @ApplicationModuleListener
  void on(SubscriptionCancelled event) {
    periods.openOf(event.subscriptionId()).ifPresent(open -> {
      if (!event.at().isAfter(open.from())) {
        periods.deleteOpen(open.id());
      } else if (event.at().isBefore(open.to())) {
        periods.endOpenAt(open.id(), event.at());
      }
    });
  }

  /** Opens the anniversary period starting at {@code from}, cut at the cancellation if there is one. */
  void openFrom(SubscriptionView subscription, Instant from) {
    Instant cancelledAt = subscription.cancelledAt();
    if (cancelledAt != null && !cancelledAt.isAfter(from)) {
      return;
    }
    var period = BillingCalendar.periodStarting(from, subscription.anchorDay());
    Instant to = cancelledAt != null && cancelledAt.isBefore(period.to()) ? cancelledAt : period.to();
    periods.insertOpen(subscription.id(), subscription.customerId(), from, to);
  }
}
