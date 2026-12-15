package io.github.samiba10.billing.customers.internal;

import io.github.samiba10.billing.customers.CustomerView;
import io.github.samiba10.billing.customers.SubscriptionView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1")
class CustomersController {

  record CreateCustomerRequest(@NotBlank String externalRef, @NotBlank String name) {}

  /** {@code startAt} defaults to now. */
  record SubscribeRequest(@NotBlank String planCode, Instant startAt) {}

  /** {@code effectiveAt} defaults to now. */
  record PlanChangeRequest(@NotBlank String planCode, Instant effectiveAt) {}

  /** {@code at} defaults to now. */
  record CancelRequest(Instant at) {}

  record CustomerDetails(long id, String externalRef, String name, List<SubscriptionView> subscriptions) {}

  private final SubscriptionService service;
  private final Clock clock;

  CustomersController(SubscriptionService service, Clock clock) {
    this.service = service;
    this.clock = clock;
  }

  /** A segment and the customer it bills. */
  record VersionUse(long id, long subscriptionId, long customerId, long planVersionId, Instant from, Instant to) {}

  /** Which subscriptions use a plan version: before correcting it, see who it bills. */
  @GetMapping("/segments")
  List<VersionUse> segments(@RequestParam long planVersionId) {
    Map<Long, Long> customerOf = new HashMap<>();
    return service.segmentsUsingVersion(planVersionId).stream()
        .map(g -> new VersionUse(g.id(), g.subscriptionId(),
            customerOf.computeIfAbsent(g.subscriptionId(), sub -> service.subscription(sub).customerId()),
            g.planVersionId(), g.from(), g.to()))
        .toList();
  }

  @PostMapping("/customers")
  @ResponseStatus(HttpStatus.CREATED)
  CustomerView create(@Valid @RequestBody CreateCustomerRequest request) {
    return service.createCustomer(request.externalRef(), request.name());
  }

  @GetMapping("/customers")
  List<CustomerView> list() {
    return service.listCustomers();
  }

  @GetMapping("/customers/{id}")
  CustomerDetails get(@PathVariable long id) {
    var customer = service.customer(id);
    return new CustomerDetails(customer.id(), customer.externalRef(), customer.name(), service.subscriptionsOf(id));
  }

  @PostMapping("/customers/{id}/subscriptions")
  @ResponseStatus(HttpStatus.CREATED)
  SubscriptionView subscribe(@PathVariable long id, @Valid @RequestBody SubscribeRequest request) {
    return service.subscribe(id, request.planCode(), orNow(request.startAt()));
  }

  @PostMapping("/subscriptions/{id}/plan-changes")
  SubscriptionView changePlan(@PathVariable long id, @Valid @RequestBody PlanChangeRequest request) {
    return service.changePlan(id, request.planCode(), orNow(request.effectiveAt()));
  }

  @PostMapping("/subscriptions/{id}/cancel")
  SubscriptionView cancel(@PathVariable long id, @RequestBody(required = false) CancelRequest request) {
    return service.cancel(id, orNow(request == null ? null : request.at()));
  }

  private Instant orNow(Instant at) {
    return at != null ? at : Instant.now(clock);
  }
}
