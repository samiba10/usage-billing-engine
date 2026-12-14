package io.github.samiba10.billing.catalog.internal;

import io.github.samiba10.billing.catalog.PlanSummary;

import io.github.samiba10.billing.catalog.MeterView;
import io.github.samiba10.billing.catalog.PlanVersionView;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.CorrectionRequest;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.CreateMeterRequest;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.CreatePlanRequest;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.CreateVersionRequest;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.PlanResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Meters and versioned plans. Versions are only created (or corrected), never updated or deleted. */
@RestController
@RequestMapping("/v1")
class CatalogController {

  private final CatalogService catalog;

  CatalogController(CatalogService catalog) {
    this.catalog = catalog;
  }

  @PostMapping("/meters")
  @ResponseStatus(HttpStatus.CREATED)
  MeterView createMeter(@Valid @RequestBody CreateMeterRequest request) {
    return catalog.createMeter(request);
  }

  @GetMapping("/meters")
  List<MeterView> meters() {
    return catalog.listMeters();
  }

  @GetMapping("/plans")
  List<PlanSummary> plans() {
    return catalog.plans();
  }

  @PostMapping("/plans")
  @ResponseStatus(HttpStatus.CREATED)
  PlanResponse createPlan(@Valid @RequestBody CreatePlanRequest request) {
    return catalog.createPlan(request);
  }

  @PostMapping("/plans/{code}/versions")
  @ResponseStatus(HttpStatus.CREATED)
  PlanVersionView createVersion(@PathVariable String code, @Valid @RequestBody CreateVersionRequest request) {
    return catalog.createVersion(code, request.effectiveFrom(), request.prices());
  }

  @GetMapping("/plans/{code}/versions")
  List<PlanVersionView> versions(@PathVariable String code) {
    return catalog.listVersions(code);
  }

  @GetMapping("/plans/{code}/versions/{version}")
  PlanVersionView version(@PathVariable String code, @PathVariable int version) {
    return catalog.version(code, version);
  }

  /** Allowed only on a locked version: the fix for a price that is already in use. */
  @PostMapping("/plans/{code}/versions/{version}/corrections")
  @ResponseStatus(HttpStatus.CREATED)
  PlanVersionView correct(@PathVariable String code, @PathVariable int version,
      @Valid @RequestBody CorrectionRequest request) {
    return catalog.correct(code, version, request.prices());
  }
}
