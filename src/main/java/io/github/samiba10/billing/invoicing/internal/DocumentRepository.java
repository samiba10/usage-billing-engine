package io.github.samiba10.billing.invoicing.internal;

import static io.github.samiba10.billing.invoicing.internal.PeriodRepository.ts;

import io.github.samiba10.billing.invoicing.DocumentType;
import io.github.samiba10.billing.invoicing.InvoiceLineView;
import io.github.samiba10.billing.invoicing.InvoiceView;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Finalized documents and their lines. Insert-only: a database trigger refuses updates and deletes. */
@Repository
class DocumentRepository {

  private static final String COLUMNS =
      "id, number, type, period_id, customer_id, period_from, period_to, total_minor, finalized_at, inputs_hash";
  /** Number order; the length first keeps INV-1000000 after INV-999999. */
  private static final String NUMBER_ORDER = " order by length(number), number";

  private final JdbcClient jdbc;

  DocumentRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  private record Header(long id, String number, DocumentType type, long periodId, long customerId, Instant from,
      Instant to, long totalMinor, Instant finalizedAt, String inputsHash) {}

  long insert(InvoiceView doc) {
    long id = jdbc.sql("""
            insert into documents (number, type, period_id, customer_id, period_from, period_to, total_minor,
                                   finalized_at, inputs_hash)
            values (:number, :type, :period, :customer, :from, :to, :total, :finalizedAt, :hash)
            returning id""")
        .param("number", doc.number()).param("type", doc.type().name())
        .param("period", doc.periodId()).param("customer", doc.customerId())
        .param("from", ts(doc.periodFrom())).param("to", ts(doc.periodTo()))
        .param("total", doc.totalMinor()).param("finalizedAt", ts(doc.finalizedAt()))
        .param("hash", doc.inputsHash())
        .query(Long.class).single();
    int lineNo = 0;
    for (var line : doc.lines()) {
      jdbc.sql("""
              insert into document_lines (document_id, line_no, segment_id, price_id, meter_code, quantity,
                                          amount_minor, explanation)
              values (:doc, :no, :segment, :price, :meter, :quantity, :amount, :explanation)""")
          .param("doc", id).param("no", ++lineNo)
          .param("segment", line.segmentId()).param("price", line.priceId()).param("meter", line.meterCode())
          .param("quantity", line.quantity()).param("amount", line.amountMinor())
          .param("explanation", line.explanation())
          .update();
    }
    return id;
  }

  void insertRatingRun(long periodId, long documentId, String inputsHash, long eventCount, String totalsJson,
      Instant at) {
    jdbc.sql("""
            insert into rating_runs (period_id, document_id, inputs_hash, event_count, totals_json, created_at)
            values (:period, :doc, :hash, :events, cast(:totals as jsonb), :at)""")
        .param("period", periodId).param("doc", documentId).param("hash", inputsHash)
        .param("events", eventCount).param("totals", totalsJson).param("at", ts(at))
        .update();
  }

  /** When the period's latest document was finalized. */
  Optional<Instant> latestFinalizedAt(long periodId) {
    return jdbc.sql("select max(finalized_at) from documents where period_id = :p")
        .param("p", periodId).query((rs, row) -> rs.getTimestamp(1)).optional()
        .filter(java.util.Objects::nonNull).map(java.sql.Timestamp::toInstant);
  }

  /** The usage and plan versions the period's latest document was rated with ({@code rating_runs.totals_json}). */
  Optional<String> latestTotalsJson(long periodId) {
    return jdbc.sql("select totals_json::text from rating_runs where period_id = :p order by id desc limit 1")
        .param("p", periodId).query(String.class).optional();
  }

  Optional<InvoiceView> byId(long id) {
    return one("id = :v", id);
  }

  Optional<InvoiceView> byNumber(String number) {
    return one("number = :v", number);
  }

  Optional<InvoiceView> invoiceOfPeriod(long periodId) {
    return one("period_id = :v and type = 'INVOICE'", periodId);
  }

  List<InvoiceView> ofPeriod(long periodId) {
    return many("period_id = :v", periodId);
  }

  List<InvoiceView> ofCustomer(long customerId) {
    return many("customer_id = :v", customerId);
  }

  /** Newest number first. */
  List<InvoiceView> latest(int limit) {
    return jdbc.sql("select " + COLUMNS + " from documents order by length(number) desc, number desc limit :limit")
        .param("limit", limit).query(DocumentRepository::header).list().stream().map(this::withLines).toList();
  }

  private Optional<InvoiceView> one(String where, Object value) {
    return jdbc.sql("select " + COLUMNS + " from documents where " + where)
        .param("v", value).query(DocumentRepository::header).optional().map(this::withLines);
  }

  private List<InvoiceView> many(String where, Object value) {
    return jdbc.sql("select " + COLUMNS + " from documents where " + where + NUMBER_ORDER)
        .param("v", value).query(DocumentRepository::header).list().stream().map(this::withLines).toList();
  }

  private InvoiceView withLines(Header h) {
    var lines = jdbc.sql("""
            select segment_id, price_id, meter_code, quantity, amount_minor, explanation
            from document_lines where document_id = :doc order by line_no""")
        .param("doc", h.id())
        .query((rs, row) -> new InvoiceLineView(rs.getLong("segment_id"), rs.getLong("price_id"),
            rs.getString("meter_code"), rs.getLong("quantity"), rs.getLong("amount_minor"), rs.getString("explanation")))
        .list();
    return new InvoiceView(h.id(), h.number(), h.type(), h.periodId(), h.customerId(), h.from(), h.to(),
        h.totalMinor(), h.finalizedAt(), h.inputsHash(), lines);
  }

  private static Header header(ResultSet rs, int row) throws SQLException {
    return new Header(rs.getLong("id"), rs.getString("number"), DocumentType.valueOf(rs.getString("type")),
        rs.getLong("period_id"), rs.getLong("customer_id"), rs.getTimestamp("period_from").toInstant(),
        rs.getTimestamp("period_to").toInstant(), rs.getLong("total_minor"),
        rs.getTimestamp("finalized_at").toInstant(), rs.getString("inputs_hash"));
  }
}
