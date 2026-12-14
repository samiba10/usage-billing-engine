package io.github.samiba10.billing.catalog;

/**
 * {@code FLAT}: recurring fee per full period, billed in arrears. {@code PER_UNIT}: quantity x unit price.
 * {@code TIERED}: graduated, each unit at its own tier. {@code VOLUME}: all units at the tier the total lands in.
 * {@code PACKAGE}: ceil(quantity / packageSize) x block price.
 */
public enum PriceType {
  FLAT,
  PER_UNIT,
  TIERED,
  VOLUME,
  PACKAGE
}
