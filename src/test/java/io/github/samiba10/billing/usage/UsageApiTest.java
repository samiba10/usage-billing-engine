package io.github.samiba10.billing.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.ingestion.EventInput;
import io.github.samiba10.billing.ingestion.IngestStatus;
import io.github.samiba10.billing.ingestion.IngestionPort;
import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.IngestionFixtures;
import io.github.samiba10.billing.support.MutableClock;
import io.github.samiba10.billing.support.PostgresTestConfig;
import io.github.samiba10.billing.support.TestClockConfig;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "billing.ingestion.api-key=" + IngestionFixtures.API_KEY)
@Import({PostgresTestConfig.class, TestClockConfig.class})
class UsageApiTest {

  private static final Instant FROM = Instant.parse("2027-01-10T00:00:00Z");
  private static final Instant TO = Instant.parse("2027-01-12T00:00:00Z");

  @LocalServerPort int port;
  @Autowired UsageApi usage;
  @Autowired IngestionPort ingestion;
  @Autowired CustomersApi customers;
  @Autowired MutableClock clock;

  private String ref;
  private long customerId;

  @BeforeEach
  void setUp() {
    clock.set(TestClockConfig.START);
    var api = new Api(port);
    CatalogFixtures.ensureApiCallsMeter(api);
    var seats = api.post("admin", "/v1/meters", "{\"code\": \"seats\", \"unit\": \"seat\", \"aggregation\": \"MAX\"}");
    assertThat(seats.status()).isIn(201, 409);
    ref = IngestionFixtures.newCustomer(api);
    customerId = customers.customerIdByExternalRef(ref).orElseThrow();
  }

  private void send(String meter, long quantity, Instant occurredAt) {
    var result = ingestion.ingest(List.of(new EventInput(UUID.randomUUID().toString(), ref, meter, quantity, occurredAt)));
    assertThat(result.get(0).status()).isEqualTo(IngestStatus.ACCEPTED);
  }

  @Test
  void sumMeterAddsUp() {
    send("api_calls", 100, FROM.plusSeconds(10));
    send("api_calls", 200, FROM.plusSeconds(20));
    send("api_calls", 300, FROM.plusSeconds(30));

    var totals = usage.totals(customerId, FROM, TO);
    assertThat(totals.byMeter()).isEqualTo(Map.of("api_calls", 600L));
    assertThat(totals.eventCount()).isEqualTo(3);
  }

  @Test
  void maxMeterTakesThePeak() {
    send("seats", 3, FROM.plusSeconds(10));
    send("seats", 7, FROM.plusSeconds(20));
    send("seats", 5, FROM.plusSeconds(30));
    send("api_calls", 1, FROM.plusSeconds(40));

    var totals = usage.totals(customerId, FROM, TO);
    assertThat(totals.byMeter()).isEqualTo(Map.of("seats", 7L, "api_calls", 1L));
    assertThat(totals.eventCount()).isEqualTo(4);
  }

  @Test
  void rangeIsHalfOpen() {
    send("api_calls", 1, FROM);  // at from: included
    send("api_calls", 10, TO);   // at to: belongs to the next range

    assertThat(usage.totals(customerId, FROM, TO).byMeter()).isEqualTo(Map.of("api_calls", 1L));
    assertThat(usage.totals(customerId, TO, TO.plus(Duration.ofDays(1))).byMeter()).isEqualTo(Map.of("api_calls", 10L));
  }

  @Test
  void emptyRangeHasNoTotals() {
    send("api_calls", 5, TO.plusSeconds(1));
    var totals = usage.totals(customerId, FROM, TO);
    assertThat(totals.byMeter()).isEmpty();
    assertThat(totals.eventCount()).isZero();
    assertThat(usage.meterCodes(customerId, FROM, TO)).isEmpty();
  }

  @Test
  void otherCustomersEventsDoNotCount() {
    send("api_calls", 5, FROM.plusSeconds(1));
    long otherCustomer = customers.customerIdByExternalRef(IngestionFixtures.newCustomer(new Api(port))).orElseThrow();
    assertThat(usage.totals(otherCustomer, FROM, TO).eventCount()).isZero();
  }

  @Test
  void receivedAfterCountsOnlyLaterArrivals() {
    send("api_calls", 1, FROM.plusSeconds(1));
    Instant cutoff = clock.instant();
    clock.advance(Duration.ofHours(1));
    send("api_calls", 1, FROM.plusSeconds(2));
    send("seats", 1, FROM.plusSeconds(3));
    send("api_calls", 1, TO.plusSeconds(3)); // outside the range

    assertThat(usage.receivedAfter(customerId, FROM, TO, cutoff)).isEqualTo(2);
    assertThat(usage.receivedAfter(customerId, FROM, TO, clock.instant())).isZero();
  }

  @Test
  void meterCodesListsMetersWithEvents() {
    send("api_calls", 0, FROM.plusSeconds(1));
    send("seats", 2, FROM.plusSeconds(2));
    assertThat(usage.meterCodes(customerId, FROM, TO)).isEqualTo(Set.of("api_calls", "seats"));
  }

  @Test
  void sumBeyondSixtyFourBitsIsAnArithmeticError() {
    long half = Long.MAX_VALUE / 2 + 1;
    send("api_calls", half, FROM.plusSeconds(1));
    send("api_calls", half, FROM.plusSeconds(2));
    assertThatThrownBy(() -> usage.totals(customerId, FROM, TO)).isInstanceOf(ArithmeticException.class);
  }

  @Test
  void rangeMustNotRunBackwards() {
    assertThatThrownBy(() -> usage.totals(customerId, TO, FROM)).isInstanceOf(IllegalArgumentException.class);
  }
}
