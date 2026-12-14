package io.github.samiba10.billing.catalog;

/** How a meter's events add up within a segment: total ({@code SUM}) or peak ({@code MAX}, e.g. seats). */
public enum Aggregation {
  SUM,
  MAX
}
