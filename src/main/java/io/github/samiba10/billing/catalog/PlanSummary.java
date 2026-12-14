package io.github.samiba10.billing.catalog;

/** A plan and how many versions it has (corrections included). */
public record PlanSummary(String code, String name, int versions) {}
