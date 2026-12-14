package io.github.samiba10.billing.invoicing.internal;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The single, gapless sequence shared by invoices and adjustments (ADR-10). Not a database sequence:
 * those skip values on rollback. The update locks the one row until the caller's transaction ends, so
 * numbers are handed out in commit order and a rolled-back finalization gives its number back.
 */
@Component
class DocumentNumbers {

  private final JdbcClient jdbc;

  DocumentNumbers(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Must run inside the transaction that stores the document. */
  @Transactional(propagation = Propagation.MANDATORY)
  String next() {
    long n = jdbc.sql("update document_sequence set next_value = next_value + 1 where id = 1 returning next_value - 1")
        .query(Long.class).single();
    return format(n);
  }

  static String format(long n) {
    return "INV-%06d".formatted(n);
  }
}
