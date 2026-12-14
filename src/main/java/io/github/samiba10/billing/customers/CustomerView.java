package io.github.samiba10.billing.customers;

/** A customer of the seller; {@code externalRef} is the seller's own id for it. */
public record CustomerView(long id, String externalRef, String name) {}
