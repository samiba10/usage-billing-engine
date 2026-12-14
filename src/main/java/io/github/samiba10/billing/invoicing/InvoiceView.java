package io.github.samiba10.billing.invoicing;

import java.time.Instant;
import java.util.List;

/**
 * A finalized document, or the upcoming invoice of an open period: then {@code id} is 0 and {@code number}
 * and {@code finalizedAt} are null, because nothing is stored. Amounts in cents.
 */
public record InvoiceView(
    long id,
    String number,
    DocumentType type,
    long periodId,
    long customerId,
    Instant periodFrom,
    Instant periodTo,
    long totalMinor,
    Instant finalizedAt,
    String inputsHash,
    List<InvoiceLineView> lines) {

  public InvoiceView {
    lines = List.copyOf(lines);
  }
}
