package io.github.samiba10.billing.reconciliation.internal;

import io.github.samiba10.billing.reconciliation.ReconStatus;
import io.github.samiba10.billing.reconciliation.ReconciliationRow;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/reconciliation")
class ReconciliationController {

  private final ReconciliationService service;

  ReconciliationController(ReconciliationService service) {
    this.service = service;
  }

  /** Rows of the latest full run, optionally one status. */
  @GetMapping
  List<ReconciliationRow> latest(@RequestParam(required = false) ReconStatus status) {
    return service.latest(status);
  }

  /** Reconciles every invoiced period now (ADMIN) and returns the rows. */
  @PostMapping("/run")
  List<ReconciliationRow> run() {
    return service.runAll();
  }
}
