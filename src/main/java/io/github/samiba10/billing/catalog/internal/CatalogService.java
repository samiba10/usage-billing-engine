package io.github.samiba10.billing.catalog.internal;

import io.github.samiba10.billing.catalog.PlanSummary;
import java.util.HashMap;
import java.util.Map;

import io.github.samiba10.billing.catalog.CatalogApi;
import io.github.samiba10.billing.catalog.MeterView;
import io.github.samiba10.billing.catalog.PlanVersionView;
import io.github.samiba10.billing.catalog.PriceType;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.CreateMeterRequest;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.CreatePlanRequest;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.PlanResponse;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.PriceRequest;
import io.github.samiba10.billing.shared.DomainException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class CatalogService implements CatalogApi {

  private final MeterRepository meters;
  private final PlanRepository plans;
  private final PlanVersionRepository versions;
  private final PlanValidator validator;
  private final Clock clock;

  CatalogService(MeterRepository meters, PlanRepository plans, PlanVersionRepository versions,
      PlanValidator validator, Clock clock) {
    this.meters = meters;
    this.plans = plans;
    this.versions = versions;
    this.validator = validator;
    this.clock = clock;
  }

  // ---- commands (REST) ----

  MeterView createMeter(CreateMeterRequest request) {
    if (meters.existsByCode(request.code())) {
      throw new DomainException("meter_exists", 409, "Meter " + request.code() + " already exists");
    }
    return meters.save(new MeterEntity(request.code(), request.unit(), request.aggregation(), Instant.now(clock))).view();
  }

  PlanResponse createPlan(CreatePlanRequest request) {
    if (plans.existsByCode(request.code())) {
      throw new DomainException("plan_exists", 409, "Plan " + request.code() + " already exists");
    }
    var plan = plans.save(new PlanEntity(request.code(), request.name(), Instant.now(clock)));
    return new PlanResponse(plan.code(), plan.name());
  }

  PlanVersionView createVersion(String planCode, Instant effectiveFrom, List<PriceRequest> prices) {
    var plan = plans.lockByCode(planCode).orElseThrow(() -> planNotFound(planCode));
    return save(plan, effectiveFrom, null, prices).view();
  }

  /** New version with the same effectiveFrom as {@code version}, which must be locked and not yet corrected. */
  PlanVersionView correct(String planCode, int version, List<PriceRequest> prices) {
    var plan = plans.lockByCode(planCode).orElseThrow(() -> planNotFound(planCode));
    var original = versions.lockByPlanAndVersion(plan, version).orElseThrow(() -> versionNotFound(planCode, version));
    if (!original.isLocked()) {
      throw new DomainException("version_not_locked", 409,
          "Version " + version + " is not in use yet; create a new version instead of a correction");
    }
    if (original.correctedById() != null) {
      throw new DomainException("version_already_corrected", 409,
          "Version " + version + " is already corrected; correct the latest correction instead");
    }
    var correction = save(plan, original.effectiveFrom(), original.id(), prices);
    original.correctedBy(correction.id());
    return correction.view();
  }

  @Transactional(readOnly = true)
  List<MeterView> listMeters() {
    return meters.findAllByOrderByCode().stream().map(MeterEntity::view).toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<PlanSummary> plans() {
    Map<Long, Long> counts = new HashMap<>();
    for (Object[] row : versions.countByPlan()) {
      counts.put((Long) row[0], (Long) row[1]);
    }
    return plans.findAllByOrderByCode().stream()
        .map(p -> new PlanSummary(p.code(), p.name(), Math.toIntExact(counts.getOrDefault(p.id(), 0L))))
        .toList();
  }

  @Transactional(readOnly = true)
  List<PlanVersionView> listVersions(String planCode) {
    var plan = plans.findByCode(planCode).orElseThrow(() -> planNotFound(planCode));
    return versions.findByPlanOrderByVersion(plan).stream().map(PlanVersionEntity::view).toList();
  }

  @Transactional(readOnly = true)
  PlanVersionView version(String planCode, int version) {
    var plan = plans.findByCode(planCode).orElseThrow(() -> planNotFound(planCode));
    return versions.findByPlanAndVersion(plan, version).orElseThrow(() -> versionNotFound(planCode, version)).view();
  }

  private PlanVersionEntity save(PlanEntity plan, Instant effectiveFrom, Long correctsId, List<PriceRequest> prices) {
    Set<String> known = prices.stream()
        .map(PriceRequest::meterCode)
        .filter(c -> c != null && meters.existsByCode(c))
        .collect(Collectors.toSet());
    validator.validate(prices, known);

    List<PriceEntity> entities = new ArrayList<>();
    for (int i = 0; i < prices.size(); i++) {
      PriceRequest p = prices.get(i);
      MeterEntity meter = p.type() == PriceType.FLAT ? null : meters.findByCode(p.meterCode()).orElseThrow();
      entities.add(new PriceEntity(i, p.type(), meter, p.amount(), p.size(),
          p.tierList().stream()
              .map(t -> new TierEmbeddable(t.from(), t.toQty(), t.unitPrice(), t.flatFee()))
              .toList()));
    }
    int next = versions.maxVersion(plan) + 1;
    return versions.save(new PlanVersionEntity(plan, next, effectiveFrom, correctsId, entities, Instant.now(clock)));
  }

  // ---- CatalogApi (other modules) ----

  @Override
  @Transactional(readOnly = true)
  public MeterView meter(String code) {
    return findMeter(code).orElseThrow(() -> new DomainException("meter_not_found", 404, "No meter " + code));
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<MeterView> findMeter(String code) {
    return meters.findByCode(code).map(MeterEntity::view);
  }

  @Override
  @Transactional(readOnly = true)
  public PlanVersionView version(long id) {
    return entity(id).view();
  }

  @Override
  @Transactional(readOnly = true)
  public PlanVersionView effectiveForBilling(long versionId) {
    var current = entity(versionId);
    while (current.correctedById() != null) {
      current = entity(current.correctedById());
    }
    return current.view();
  }

  @Override
  public void lock(long versionId) {
    entity(versionId).lock();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<PlanVersionView> versionEffectiveAt(String planCode, Instant at) {
    var plan = plans.findByCode(planCode).orElseThrow(() -> planNotFound(planCode));
    return versions.inEffectAt(plan, at).map(PlanVersionEntity::view);
  }

  @Override
  @Transactional(readOnly = true)
  public PlanVersionView latest(String planCode) {
    var plan = plans.findByCode(planCode).orElseThrow(() -> planNotFound(planCode));
    return versions.latestUncorrected(plan)
        .orElseThrow(() -> new DomainException("version_not_found", 404, "Plan " + planCode + " has no versions"))
        .view();
  }

  private PlanVersionEntity entity(long id) {
    return versions.findById(id)
        .orElseThrow(() -> new DomainException("version_not_found", 404, "No plan version with id " + id));
  }

  private static DomainException planNotFound(String code) {
    return new DomainException("plan_not_found", 404, "No plan " + code);
  }

  private static DomainException versionNotFound(String planCode, int version) {
    return new DomainException("version_not_found", 404, "Plan " + planCode + " has no version " + version);
  }
}
