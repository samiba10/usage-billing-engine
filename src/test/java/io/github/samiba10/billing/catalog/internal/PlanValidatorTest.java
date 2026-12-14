package io.github.samiba10.billing.catalog.internal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.samiba10.billing.catalog.PriceType;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.PriceRequest;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.TierRequest;
import io.github.samiba10.billing.shared.DomainException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PlanValidatorTest {

  private static final Set<String> METERS = Set.of("api_calls", "storage_mb_hours");
  private final PlanValidator validator = new PlanValidator();

  private static TierRequest tier(long from, Long to, long unitPriceMicros) {
    return new TierRequest(from, to, unitPriceMicros, 0L);
  }

  private static PriceRequest tiered(String meter, TierRequest... tiers) {
    return new PriceRequest(PriceType.TIERED, meter, null, null, List.of(tiers));
  }

  private static PriceRequest flat(long micros) {
    return new PriceRequest(PriceType.FLAT, null, micros, null, null);
  }

  private void assertInvalid(List<PriceRequest> prices, String ruleFragment) {
    assertThatThrownBy(() -> validator.validate(prices, METERS))
        .isInstanceOfSatisfying(DomainException.class, e -> {
          org.assertj.core.api.Assertions.assertThat(e.code()).isEqualTo("invalid_plan");
          org.assertj.core.api.Assertions.assertThat(e.status()).isEqualTo(400);
        })
        .hasMessageContaining(ruleFragment);
  }

  @Test
  void validThreeTierPlanPasses() {
    var prices = List.of(flat(49_000_000),
        tiered("api_calls", tier(0, 1000L, 0), tier(1000, 10000L, 1000), tier(10000, null, 500)));
    assertThatCode(() -> validator.validate(prices, METERS)).doesNotThrowAnyException();
  }

  @Test
  void gapBetweenTiersIsInvalid() {
    assertInvalid(List.of(tiered("api_calls", tier(0, 1000L, 0), tier(1500, null, 500))), "contiguous");
  }

  @Test
  void twoUnboundedTiersAreInvalid() {
    assertInvalid(List.of(tiered("api_calls", tier(0, null, 0), tier(1000, null, 500))), "unbounded");
  }

  @Test
  void firstTierMustStartAtZero() {
    assertInvalid(List.of(tiered("api_calls", tier(100, null, 0))), "start at 0");
  }

  @Test
  void lastTierMustBeUnbounded() {
    assertInvalid(List.of(tiered("api_calls", tier(0, 1000L, 0))), "unbounded");
  }

  @Test
  void tierMustEndAfterItStarts() {
    assertInvalid(List.of(tiered("api_calls", tier(0, 0L, 0), tier(0, null, 1))), "toQty > fromQty");
  }

  @Test
  void tieredPriceNeedsTiers() {
    assertInvalid(List.of(new PriceRequest(PriceType.VOLUME, "api_calls", null, null, List.of())), "tiers");
  }

  @Test
  void packageNeedsPositiveSize() {
    assertInvalid(List.of(new PriceRequest(PriceType.PACKAGE, "api_calls", 1_000_000L, 0L, null)), "packageSize");
  }

  @Test
  void usagePriceNeedsExistingMeter() {
    assertInvalid(List.of(new PriceRequest(PriceType.PER_UNIT, "unknown_meter", 400L, null, null)), "unknown meter");
    assertInvalid(List.of(new PriceRequest(PriceType.PER_UNIT, null, 400L, null, null)), "meterCode");
  }

  @Test
  void flatPriceHasNoMeter() {
    assertInvalid(List.of(new PriceRequest(PriceType.FLAT, "api_calls", 1L, null, null)), "FLAT");
  }

  @Test
  void atMostOnePricePerMeter() {
    assertInvalid(List.of(
        new PriceRequest(PriceType.PER_UNIT, "api_calls", 400L, null, null),
        new PriceRequest(PriceType.PACKAGE, "api_calls", 1_000_000L, 1000L, null)), "one price per meter");
  }

  @Test
  void atMostOneFlatFee() {
    assertInvalid(List.of(flat(1), flat(2)), "one FLAT");
  }

  @Test
  void amountsMustNotBeNegative() {
    assertInvalid(List.of(flat(-1)), ">= 0");
    assertInvalid(List.of(tiered("api_calls", tier(0, null, -5))), ">= 0");
  }

  @Test
  void versionNeedsAtLeastOnePrice() {
    assertInvalid(List.of(), "at least one price");
  }
}
