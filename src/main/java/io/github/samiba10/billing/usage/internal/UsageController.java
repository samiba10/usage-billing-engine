package io.github.samiba10.billing.usage.internal;

import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.shared.DomainException;
import io.github.samiba10.billing.usage.UsageApi;
import io.github.samiba10.billing.usage.UsageTotals;
import java.time.Instant;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A customer's usage in {@code [from, to)}: the same totals billing rates. */
@RestController
class UsageController {

  private final UsageApi usage;
  private final CustomersApi customers;

  UsageController(UsageApi usage, CustomersApi customers) {
    this.usage = usage;
    this.customers = customers;
  }

  @GetMapping("/v1/customers/{id}/usage")
  UsageTotals usage(@PathVariable long id, @RequestParam Instant from, @RequestParam Instant to) {
    if (!from.isBefore(to)) {
      throw new DomainException("validation_failed", 400, "from must be before to");
    }
    if (!customers.customerExists(id)) {
      throw new DomainException("customer_not_found", 404, "No customer " + id);
    }
    return usage.totals(id, from, to);
  }
}
