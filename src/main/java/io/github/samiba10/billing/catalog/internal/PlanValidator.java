package io.github.samiba10.billing.catalog.internal;

import io.github.samiba10.billing.catalog.PriceType;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.PriceRequest;
import io.github.samiba10.billing.catalog.internal.CatalogRequests.TierRequest;
import io.github.samiba10.billing.shared.DomainException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Rules a plan version's prices must meet. A broken rule -> 400 {@code invalid_plan}, the rule in the message. */
@Component
class PlanValidator {

  void validate(List<PriceRequest> prices, Set<String> knownMeterCodes) {
    if (prices.isEmpty()) {
      fail("a version needs at least one price");
    }
    Set<String> metersUsed = new HashSet<>();
    int flatCount = 0;
    for (int i = 0; i < prices.size(); i++) {
      PriceRequest p = prices.get(i);
      String at = "prices[" + i + "]: ";
      if (p.type() == null) {
        fail(at + "type is required");
      }
      if (p.amount() < 0 || p.size() < 0) {
        fail(at + "amountMicros and packageSize must be >= 0");
      }
      if (p.type() == PriceType.FLAT) {
        if (p.meterCode() != null || !p.tierList().isEmpty() || p.size() != 0) {
          fail(at + "a FLAT price has no meterCode, tiers or packageSize");
        }
        if (++flatCount > 1) {
          fail(at + "at most one FLAT price per version");
        }
        continue;
      }
      if (p.meterCode() == null) {
        fail(at + p.type() + " needs a meterCode");
      }
      if (!knownMeterCodes.contains(p.meterCode())) {
        fail(at + "unknown meter " + p.meterCode());
      }
      if (!metersUsed.add(p.meterCode())) {
        fail(at + "at most one price per meter per version (" + p.meterCode() + ")");
      }
      switch (p.type()) {
        case PER_UNIT -> noTiers(at, p);
        case PACKAGE -> {
          noTiers(at, p);
          if (p.size() <= 0) {
            fail(at + "PACKAGE needs packageSize > 0");
          }
        }
        case TIERED, VOLUME -> validateTiers(at, p.tierList());
        default -> throw new IllegalStateException(p.type().name());
      }
    }
  }

  private static void noTiers(String at, PriceRequest p) {
    if (!p.tierList().isEmpty()) {
      fail(at + p.type() + " has no tiers");
    }
  }

  private static void validateTiers(String at, List<TierRequest> tiers) {
    if (tiers.isEmpty()) {
      fail(at + "TIERED and VOLUME prices need tiers");
    }
    if (tiers.get(0).from() != 0) {
      fail(at + "the first tier must start at 0");
    }
    for (int t = 0; t < tiers.size(); t++) {
      TierRequest tier = tiers.get(t);
      String tierAt = at + "tiers[" + t + "]: ";
      boolean last = t == tiers.size() - 1;
      if (tier.from() < 0 || tier.unitPrice() < 0 || tier.flatFee() < 0) {
        fail(tierAt + "quantities and prices must be >= 0");
      }
      if (tier.toQty() == null) {
        if (!last) {
          fail(tierAt + "only the last tier may be unbounded");
        }
        continue;
      }
      if (last) {
        fail(tierAt + "the last tier must be unbounded (toQty null)");
      }
      if (tier.toQty() <= tier.from()) {
        fail(tierAt + "toQty > fromQty required");
      }
      if (tiers.get(t + 1).from() != tier.toQty()) {
        fail(tierAt + "tiers must be sorted and contiguous (toQty == next fromQty)");
      }
    }
  }

  private static void fail(String rule) {
    throw new DomainException("invalid_plan", 400, rule);
  }
}
