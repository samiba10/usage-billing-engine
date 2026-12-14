package io.github.samiba10.billing.catalog.internal;

import io.github.samiba10.billing.catalog.Aggregation;
import io.github.samiba10.billing.catalog.PriceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;

/** Request bodies of the catalog endpoints. Missing amounts mean 0; {@link PlanValidator} checks the rest. */
final class CatalogRequests {

  private CatalogRequests() {}

  static final String CODE = "[a-z][a-z0-9_-]{0,63}";

  record CreateMeterRequest(
      @NotBlank @Pattern(regexp = CODE) String code,
      @NotBlank String unit,
      @NotNull Aggregation aggregation) {}

  record CreatePlanRequest(@NotBlank @Pattern(regexp = CODE) String code, @NotBlank String name) {}

  record CreateVersionRequest(@NotNull Instant effectiveFrom, @NotNull @Valid List<PriceRequest> prices) {}

  record CorrectionRequest(@NotNull @Valid List<PriceRequest> prices) {}

  record PriceRequest(
      @NotNull PriceType type, String meterCode, Long amountMicros, Long packageSize, List<TierRequest> tiers) {

    long amount() {
      return amountMicros == null ? 0 : amountMicros;
    }

    long size() {
      return packageSize == null ? 0 : packageSize;
    }

    List<TierRequest> tierList() {
      return tiers == null ? List.of() : tiers;
    }
  }

  record TierRequest(Long fromQty, Long toQty, Long unitPriceMicros, Long flatFeeMicros) {

    long from() {
      return fromQty == null ? 0 : fromQty;
    }

    long unitPrice() {
      return unitPriceMicros == null ? 0 : unitPriceMicros;
    }

    long flatFee() {
      return flatFeeMicros == null ? 0 : flatFeeMicros;
    }
  }

  record PlanResponse(String code, String name) {}
}
