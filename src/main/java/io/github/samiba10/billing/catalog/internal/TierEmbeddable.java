package io.github.samiba10.billing.catalog.internal;

import io.github.samiba10.billing.catalog.TierView;
import jakarta.persistence.Embeddable;

@Embeddable
class TierEmbeddable {

  private long fromQty;
  private Long toQty;
  private long unitPriceMicros;
  private long flatFeeMicros;

  protected TierEmbeddable() {}

  TierEmbeddable(long fromQty, Long toQty, long unitPriceMicros, long flatFeeMicros) {
    this.fromQty = fromQty;
    this.toQty = toQty;
    this.unitPriceMicros = unitPriceMicros;
    this.flatFeeMicros = flatFeeMicros;
  }

  TierView view() {
    return new TierView(fromQty, toQty, unitPriceMicros, flatFeeMicros);
  }
}
