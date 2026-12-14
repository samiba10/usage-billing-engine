package io.github.samiba10.billing.invoicing.internal;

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

  InvoicesController(InvoicingService service) {
    this.service = service;
  }

  /** A customer's finalized documents, in number order. */
  @GetMapping("/invoices")
  List<InvoiceView> list(@RequestParam long customerId) {
    return service.documentsOfCustomer(customerId);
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
