package io.github.samiba10.billing.catalog;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** What other modules may ask of the catalog. Unknown ids and codes throw a 404 {@code DomainException}. */
public interface CatalogApi {

  /** Every plan, by code. */
  List<PlanSummary> plans();

  MeterView meter(String code);

  Optional<MeterView> findMeter(String code);

  PlanVersionView version(long id);

  /** The version billing must use for {@code versionId}: follows the correction chain to its last link. */
  PlanVersionView effectiveForBilling(long versionId);

  /** Marks the version as in use; from then on it can only be corrected. Idempotent. */
  void lock(long versionId);

  /**
   * The version in force at {@code at}: the newest uncorrected version with {@code effectiveFrom <= at}
   * (ties: highest version number). Empty if none had started yet. Unknown plan -> 404.
   */
  Optional<PlanVersionView> versionEffectiveAt(String planCode, Instant at);

  /** The newest version by {@code effectiveFrom} that has not been corrected (ties: highest version number). */
  PlanVersionView latest(String planCode);
}
