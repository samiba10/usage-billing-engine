package io.github.samiba10.billing.catalog.internal;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface MeterRepository extends JpaRepository<MeterEntity, Long> {

  Optional<MeterEntity> findByCode(String code);

  boolean existsByCode(String code);

  List<MeterEntity> findAllByOrderByCode();
}

interface PlanRepository extends JpaRepository<PlanEntity, Long> {

  Optional<PlanEntity> findByCode(String code);

  List<PlanEntity> findAllByOrderByCode();

  /** Row lock on the plan: versions get their numbers one at a time. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from PlanEntity p where p.code = :code")
  Optional<PlanEntity> lockByCode(String code);

  boolean existsByCode(String code);
}

interface PlanVersionRepository extends JpaRepository<PlanVersionEntity, Long> {

  List<PlanVersionEntity> findByPlanOrderByVersion(PlanEntity plan);

  Optional<PlanVersionEntity> findByPlanAndVersion(PlanEntity plan, int version);

  /** Row lock: two corrections of one version run one after the other. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select v from PlanVersionEntity v where v.plan = :plan and v.version = :version")
  Optional<PlanVersionEntity> lockByPlanAndVersion(PlanEntity plan, int version);

  @Query("select coalesce(max(v.version), 0) from PlanVersionEntity v where v.plan = :plan")
  int maxVersion(PlanEntity plan);

  /** Rows of {plan id, version count}. */
  @Query("select v.plan.id, count(v) from PlanVersionEntity v group by v.plan.id")
  List<Object[]> countByPlan();

  @Query("""
      select v from PlanVersionEntity v
      where v.plan = :plan and v.correctedById is null
      order by v.effectiveFrom desc, v.version desc
      limit 1""")
  Optional<PlanVersionEntity> latestUncorrected(PlanEntity plan);

  @Query("""
      select v from PlanVersionEntity v
      where v.plan = :plan and v.correctedById is null and v.effectiveFrom <= :at
      order by v.effectiveFrom desc, v.version desc
      limit 1""")
  Optional<PlanVersionEntity> inEffectAt(PlanEntity plan, java.time.Instant at);
}
