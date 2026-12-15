package io.github.samiba10.billing.reconciliation.internal;

import io.github.samiba10.billing.reconciliation.ExplorerEvent;
import io.github.samiba10.billing.shared.DomainException;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class EventExplorerController {

  private final EventExplorer explorer;

  EventExplorerController(EventExplorer explorer) {
    this.explorer = explorer;
  }

  /** A customer's events, newest first, with duplicate / late / unbilled flags; {@code eventId} is a prefix. */
  @GetMapping("/v1/explorer/events")
  List<ExplorerEvent> events(@RequestParam long customerId,
      @RequestParam(defaultValue = "") String eventId,
      @RequestParam(defaultValue = "100") int limit) {
    if (limit < 1 || limit > 500) {
      throw new DomainException("validation_failed", 400, "limit must be between 1 and 500");
    }
    return explorer.events(customerId, eventId, limit);
  }
}
