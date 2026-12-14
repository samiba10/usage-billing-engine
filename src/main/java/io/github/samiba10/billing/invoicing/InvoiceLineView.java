package io.github.samiba10.billing.invoicing;

/** One priced line: a price of a segment's plan version. {@code meterCode} is null for FLAT fees. */
public record InvoiceLineView(
    long segmentId, long priceId, String meterCode, long quantity, long amountMinor, String explanation) {}
