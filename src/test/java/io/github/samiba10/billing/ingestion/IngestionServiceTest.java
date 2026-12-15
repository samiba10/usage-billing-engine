package io.github.samiba10.billing.ingestion;

import static io.github.samiba10.billing.ingestion.IngestStatus.ACCEPTED;
import static io.github.samiba10.billing.ingestion.IngestStatus.CONFLICT;
import static io.github.samiba10.billing.ingestion.IngestStatus.DUPLICATE;
import static io.github.samiba10.billing.ingestion.IngestStatus.REJECTED;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.IngestionFixtures;
import io.github.samiba10.billing.support.MutableClock;
import io.github.samiba10.billing.support.PostgresTestConfig;
import io.github.samiba10.billing.support.TestClockConfig;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "billing.ingestion.api-key=" + IngestionFixtures.API_KEY)
@Import({PostgresTestConfig.class, TestClockConfig.class})
class IngestionServiceTest {

  private static final Instant NOW = TestClockConfig.START;
  private static final Instant AN_HOUR_AGO = NOW.minus(Duration.ofHours(1));

  @LocalServerPort int port;
  @Autowired IngestionPort ingestion;
  @Autowired MutableClock clock;
  @Autowired JdbcClient jdbc;

  private String customer;

  @BeforeEach
  void setUp() {
    clock.set(NOW);
    var api = new Api(port);
    CatalogFixtures.ensureApiCallsMeter(api);
    customer = IngestionFixtures.newCustomer(api);
  }

  private EventInput event(String id, long quantity) {
    return new EventInput(id, customer, "api_calls", quantity, AN_HOUR_AGO);
  }

  private long storedRows() {
    return jdbc.sql("""
        select count(*) from usage_events e join customers c on c.id = e.customer_id where c.external_ref = :ref""")
        .param("ref", customer).query(Long.class).single();
  }

  @Test
  void acceptedOnceThenDuplicate() {
    assertThat(ingestion.ingest(List.of(event("e1", 10))))
        .containsExactly(new IngestResult("e1", ACCEPTED, null));
    assertThat(ingestion.ingest(List.of(event("e1", 10))))
        .containsExactly(new IngestResult("e1", DUPLICATE, null));
    assertThat(storedRows()).isEqualTo(1);
  }

  @Test
  void sameIdWithDifferentPayloadIsConflict() {
    ingestion.ingest(List.of(event("e1", 10)));
    var result = ingestion.ingest(List.of(event("e1", 11)));
    assertThat(result).containsExactly(new IngestResult("e1", CONFLICT, "payload_differs"));
    assertThat(storedRows()).isEqualTo(1);
  }

  @Test
  void negativeQuantityIsRejectedAndZeroIsAccepted() {
    assertThat(ingestion.ingest(List.of(event("neg", -1), event("zero", 0))))
        .containsExactly(
            new IngestResult("neg", REJECTED, "negative_quantity"),
            new IngestResult("zero", ACCEPTED, null));
    assertThat(storedRows()).isEqualTo(1);
  }

  @Test
  void futureToleranceIsFiveMinutesInclusive() {
    var atLimit = new EventInput("at-limit", customer, "api_calls", 1, NOW.plus(Duration.ofMinutes(5)));
    var pastLimit = new EventInput("past-limit", customer, "api_calls", 1, NOW.plus(Duration.ofMinutes(5)).plusMillis(1));
    assertThat(ingestion.ingest(List.of(atLimit, pastLimit)))
        .containsExactly(
            new IngestResult("at-limit", ACCEPTED, null),
            new IngestResult("past-limit", REJECTED, "future_event"));
  }

  @Test
  void unknownMeterOrCustomerIsRejectedAndTheRestOfTheBatchIsProcessed() {
    var unknownMeter = new EventInput("m", customer, "no_such_meter", 1, AN_HOUR_AGO);
    var unknownCustomer = new EventInput("c", "nobody-" + customer, "api_calls", 1, AN_HOUR_AGO);
    assertThat(ingestion.ingest(List.of(event("ok-1", 1), unknownMeter, unknownCustomer, event("ok-2", 2))))
        .containsExactly(
            new IngestResult("ok-1", ACCEPTED, null),
            new IngestResult("m", REJECTED, "unknown_meter"),
            new IngestResult("c", REJECTED, "unknown_customer"),
            new IngestResult("ok-2", ACCEPTED, null));
    assertThat(storedRows()).isEqualTo(2);
  }

  @Test
  void blankOrTooLongEventIdIsRejected() {
    assertThat(ingestion.ingest(List.of(event(" ", 1), event("x".repeat(129), 1), event("x".repeat(128), 1))))
        .extracting(IngestResult::status, IngestResult::reason)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(REJECTED, "blank_event_id"),
            org.assertj.core.groups.Tuple.tuple(REJECTED, "event_id_too_long"),
            org.assertj.core.groups.Tuple.tuple(ACCEPTED, null));
  }

  @Test
  void sameIdTwiceInOneBatchIsCountedOnce() {
    assertThat(ingestion.ingest(List.of(event("twice", 5), event("twice", 5), event("twice", 6))))
        .containsExactly(
            new IngestResult("twice", ACCEPTED, null),
            new IngestResult("twice", DUPLICATE, null),
            new IngestResult("twice", CONFLICT, "payload_differs"));
    assertThat(storedRows()).isEqualTo(1);
  }

  @Test
  void storedEventKeepsItsValuesAndReceivedAt() {
    ingestion.ingest(List.of(event("stored", 42)));
    var row = jdbc.sql("""
        select e.quantity, e.meter_code, e.occurred_at, e.received_at, e.payload_hash
        from usage_events e join customers c on c.id = e.customer_id
        where c.external_ref = :ref and e.event_id = 'stored'""")
        .param("ref", customer).query().singleRow();
    assertThat(row.get("quantity")).isEqualTo(42L);
    assertThat(row.get("meter_code")).isEqualTo("api_calls");
    assertThat(((java.sql.Timestamp) row.get("occurred_at")).toInstant()).isEqualTo(AN_HOUR_AGO);
    assertThat(((java.sql.Timestamp) row.get("received_at")).toInstant()).isEqualTo(NOW);
    assertThat((String) row.get("payload_hash")).hasSize(64);
  }

  private int duplicateCount(String eventId) {
    return jdbc.sql("""
        select e.duplicate_count from usage_events e join customers c on c.id = e.customer_id
        where c.external_ref = :ref and e.event_id = :eventId""")
        .param("ref", customer).param("eventId", eventId).query(Integer.class).single();
  }

  @Test
  void duplicatesAreCounted() {
    assertThat(ingestion.ingest(List.of(event("dup", 10))))
        .containsExactly(new IngestResult("dup", ACCEPTED, null));
    assertThat(duplicateCount("dup")).isZero();
    assertThat(ingestion.ingest(List.of(event("dup", 10), event("dup", 10))))
        .containsExactly(new IngestResult("dup", DUPLICATE, null), new IngestResult("dup", DUPLICATE, null));
    assertThat(duplicateCount("dup")).isEqualTo(2);

    assertThat(ingestion.ingest(List.of(event("dup", 11))))
        .containsExactly(new IngestResult("dup", CONFLICT, "payload_differs"));
    assertThat(duplicateCount("dup")).isEqualTo(2);
  }
}
