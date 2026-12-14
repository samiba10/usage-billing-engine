package io.github.samiba10.billing.invoicing.internal;

import java.time.Clock;

import io.github.samiba10.billing.shared.DomainException;

import io.github.samiba10.billing.invoicing.PeriodRef;

import io.github.samiba10.billing.invoicing.InvoiceView;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1")
class InvoicesController {

  private final InvoicingService service;
  private final Clock clock;

  InvoicesController(InvoicingService service, Clock clock) {
    this.service = service;
    this.clock = clock;
  }

  /** A job run from the dashboard, the simulator or a benchmark: how many it did and how long it took. */
  record JobRun(int count, long millis) {}

  /**
   * With {@code customerId}: that customer's documents, in number order. Without: the newest documents of all
   * customers, newest first, {@code limit} 1..500 (default 100).
   */
  @GetMapping("/invoices")
  List<InvoiceView> list(@RequestParam(required = false) Long customerId,
      @RequestParam(defaultValue = "100") int limit) {
    if (customerId != null) {
      return service.documentsOfCustomer(customerId);
    }
    if (limit < 1 || limit > 500) {
      throw new DomainException("validation_failed", 400, "limit must be between 1 and 500");
    }
    return service.latestDocuments(limit);
  }

  /** The customer's billing periods, newest first. */
  @GetMapping("/customers/{id}/periods")
  List<PeriodRef> periods(@PathVariable long id) {
    return service.periodsOfCustomer(id);
  }

  /** Runs the close job now (ADMIN): finalizes every OPEN period whose grace window has passed. */
  @PostMapping("/periods/close-due")
  JobRun closeDue() {
    long start = System.nanoTime();
    int count = service.closeDue(clock.instant());
    return new JobRun(count, elapsedMillis(start));
  }

  /** Runs the re-rate job now (ADMIN): {@code count} = adjustments issued. */
  @PostMapping("/periods/rerate-due")
  JobRun rerateDue() {
    long start = System.nanoTime();
    int count = service.rerateDue();
    return new JobRun(count, elapsedMillis(start));
  }

  private static long elapsedMillis(long startNanos) {
    return (System.nanoTime() - startNanos) / 1_000_000;
  }

  @GetMapping("/invoices/{number}")
  InvoiceView get(@PathVariable String number) {
    return service.document(number);
  }

  /** What the open period would bill if it closed now. Not stored: {@code number} is null. */
  @GetMapping("/customers/{id}/invoices/upcoming")
  InvoiceView upcoming(@PathVariable long id) {
    return service.upcoming(id);
  }

  /** Finalizes the period now (ADMIN). 409 {@code grace_not_elapsed} before end + grace. Idempotent. */
  @PostMapping("/periods/{id}/finalize")
  InvoiceView finalizePeriod(@PathVariable long id) {
    return service.finalizePeriod(id);
  }

  /** Bills what changed since the period's documents (ADMIN): 201 with the ADJUSTMENT, or 204 when nothing did. */
  @PostMapping("/periods/{id}/rerate")
  ResponseEntity<InvoiceView> rerate(@PathVariable long id) {
    return service.rerate(id).map(doc -> ResponseEntity.status(201).body(doc))
        .orElseGet(() -> ResponseEntity.noContent().build());
  }

  /** The invoice and adjustments of a period, in number order. */
  @GetMapping("/periods/{id}/documents")
  List<InvoiceView> documents(@PathVariable long id) {
    return service.documentsForPeriod(id);
  }
}
