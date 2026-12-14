package io.github.samiba10.billing.customers.internal;

import static io.github.samiba10.billing.support.CatalogFixtures.PRO_PRICES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.samiba10.billing.catalog.CatalogApi;
import io.github.samiba10.billing.customers.CustomersApi;
import io.github.samiba10.billing.customers.OpenPeriodLookup;
import io.github.samiba10.billing.customers.PlanChanged;
import io.github.samiba10.billing.customers.SubscriptionCancelled;
import io.github.samiba10.billing.customers.SubscriptionStarted;
import io.github.samiba10.billing.shared.DomainException;
import io.github.samiba10.billing.support.Api;
import io.github.samiba10.billing.support.CatalogFixtures;
import io.github.samiba10.billing.support.PostgresTestConfig;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({PostgresTestConfig.class, SubscriptionServiceTest.StubPeriods.class})
@RecordApplicationEvents
class SubscriptionServiceTest {

  /** Stands in for invoicing (Task 8): the open period starts wherever the test says. */
  @TestConfiguration(proxyBeanMethods = false)
  static class StubPeriods {
    static volatile Instant openPeriodStart;

    @Bean
    @Primary // wins over invoicing's real lookup: these tests drive the open period start by hand
    OpenPeriodLookup openPeriodLookup() {
      return subscriptionId -> Optional.ofNullable(openPeriodStart);
    }
  }

  private static final Instant DEC_1 = Instant.parse("2026-12-01T00:00:00Z");
  private static final Instant JAN_10 = Instant.parse("2027-01-10T09:00:00Z");
  private static final Instant JAN_20 = Instant.parse("2027-01-20T00:00:00Z");
  private static final Instant FEB_1 = Instant.parse("2027-02-01T00:00:00Z");

  @LocalServerPort int port;
  @Autowired SubscriptionService service;
  @Autowired CustomersApi customers;
  @Autowired CatalogApi catalog;
  @Autowired ApplicationEvents events;

  private String pro;
  private String basic;
  private long proV1;
  private long basicV1;
  private long customerId;
  private String externalRef;

  @BeforeEach
  void setUp() {
    StubPeriods.openPeriodStart = null;
    var api = new Api(port);
    CatalogFixtures.ensureApiCallsMeter(api);
    pro = CatalogFixtures.uniquePlanCode("pro");
    basic = CatalogFixtures.uniquePlanCode("basic");
    CatalogFixtures.createPlan(api, pro);
    CatalogFixtures.createPlan(api, basic);
    proV1 = CatalogFixtures.createVersion(api, pro, DEC_1.toString(), PRO_PRICES);
    basicV1 = CatalogFixtures.createVersion(api, basic, DEC_1.toString(), "[{\"type\": \"FLAT\", \"amountMicros\": 9000000}]");
    externalRef = "cust-" + UUID.randomUUID();
    customerId = service.createCustomer(externalRef, "Acme").id();
  }

  @Test
  void subscribeOpensOneSegmentLocksTheVersionAndPublishesAnEvent() {
    var sub = service.subscribe(customerId, pro, JAN_10);

    assertThat(sub.customerId()).isEqualTo(customerId);
    assertThat(sub.anchorDay()).isEqualTo(10);
    assertThat(sub.startedAt()).isEqualTo(JAN_10);
    assertThat(sub.cancelledAt()).isNull();
    assertThat(sub.segments()).hasSize(1);
    var segment = sub.segments().get(0);
    assertThat(segment.planVersionId()).isEqualTo(proV1);
    assertThat(segment.from()).isEqualTo(JAN_10);
    assertThat(segment.to()).isNull();
    assertThat(catalog.version(proV1).locked()).isTrue();

    assertThat(events.stream(SubscriptionStarted.class))
        .containsExactly(new SubscriptionStarted(sub.id(), customerId, JAN_10, 10));
  }

  @Test
  void subscribeUsesTheVersionInEffectAtTheStart() {
    var api = new Api(port);
    long proV2 = CatalogFixtures.createVersion(api, pro, FEB_1.toString(), PRO_PRICES.replace("49000000", "59000000"));

    var sub = service.subscribe(customerId, pro, JAN_10);
    assertThat(sub.segments().get(0).planVersionId()).isEqualTo(proV1);
    assertThat(catalog.version(proV2).locked()).isFalse();
  }

  @Test
  void noVersionInEffectAtTheStartIs422() {
    assertThatThrownBy(() -> service.subscribe(customerId, pro, Instant.parse("2026-11-01T00:00:00Z")))
        .isInstanceOfSatisfying(DomainException.class, e -> {
          assertThat(e.code()).isEqualTo("no_version_in_effect");
          assertThat(e.status()).isEqualTo(422);
        });
  }

  @Test
  void planChangeSplitsTheSegmentAtTheChangeInstant() {
    var sub = service.subscribe(customerId, pro, JAN_10);
    var changed = service.changePlan(sub.id(), basic, JAN_20);

    assertThat(changed.segments()).hasSize(2);
    var old = changed.segments().get(0);
    var next = changed.segments().get(1);
    assertThat(old.planVersionId()).isEqualTo(proV1);
    assertThat(old.from()).isEqualTo(JAN_10);
    assertThat(old.to()).isEqualTo(JAN_20);
    assertThat(next.planVersionId()).isEqualTo(basicV1);
    assertThat(next.from()).isEqualTo(JAN_20);
    assertThat(next.to()).isNull();
    assertThat(catalog.version(basicV1).locked()).isTrue();

    assertThat(events.stream(PlanChanged.class))
        .containsExactly(new PlanChanged(sub.id(), old.id(), next.id(), JAN_20));
  }

  @Test
  void planChangeBeforeTheOpenPeriodStartIs422() {
    var sub = service.subscribe(customerId, pro, JAN_10);
    StubPeriods.openPeriodStart = Instant.parse("2027-02-10T09:00:00Z");

    assertThatThrownBy(() -> service.changePlan(sub.id(), basic, Instant.parse("2027-02-05T00:00:00Z")))
        .isInstanceOfSatisfying(DomainException.class, e -> {
          assertThat(e.code()).isEqualTo("change_in_closed_period");
          assertThat(e.status()).isEqualTo(422);
        });
    // exactly at the open period start is allowed
    assertThat(service.changePlan(sub.id(), basic, Instant.parse("2027-02-10T09:00:00Z")).segments()).hasSize(2);
  }

  @Test
  void planChangeMustBeAfterTheCurrentSegmentStarts() {
    var sub = service.subscribe(customerId, pro, JAN_10);
    assertThatThrownBy(() -> service.changePlan(sub.id(), basic, JAN_10))
        .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("invalid_change_time"));
  }

  @Test
  void changeToTheSameVersionIs422() {
    var sub = service.subscribe(customerId, pro, JAN_10);
    assertThatThrownBy(() -> service.changePlan(sub.id(), pro, JAN_20))
        .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("same_plan_version"));
  }

  @Test
  void cancelClosesTheLastSegmentAndPublishesAnEvent() {
    var sub = service.subscribe(customerId, pro, JAN_10);
    service.changePlan(sub.id(), basic, JAN_20);
    var cancelled = service.cancel(sub.id(), FEB_1);

    assertThat(cancelled.cancelledAt()).isEqualTo(FEB_1);
    assertThat(cancelled.segments().get(1).to()).isEqualTo(FEB_1);
    assertThat(events.stream(SubscriptionCancelled.class)).containsExactly(new SubscriptionCancelled(sub.id(), FEB_1));

    assertThatThrownBy(() -> service.cancel(sub.id(), FEB_1))
        .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("subscription_cancelled"));
    assertThatThrownBy(() -> service.changePlan(sub.id(), pro, FEB_1.plusSeconds(60)))
        .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("subscription_cancelled"));
  }

  @Test
  void cancelInAClosedPeriodIs422() {
    var sub = service.subscribe(customerId, pro, JAN_10);
    StubPeriods.openPeriodStart = Instant.parse("2027-02-10T09:00:00Z");
    assertThatThrownBy(() -> service.cancel(sub.id(), FEB_1))
        .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("change_in_closed_period"));
  }

  @Test
  void secondActiveSubscriptionIs409() {
    service.subscribe(customerId, pro, JAN_10);
    assertThatThrownBy(() -> service.subscribe(customerId, basic, JAN_20))
        .isInstanceOfSatisfying(DomainException.class, e -> {
          assertThat(e.code()).isEqualTo("subscription_exists");
          assertThat(e.status()).isEqualTo(409);
        });
  }

  @Test
  void newSubscriptionAfterACancellationTakesEffectOnlyOnceTheOldOneEnded() {
    var first = service.subscribe(customerId, pro, JAN_10);
    service.cancel(first.id(), FEB_1);
    assertThatThrownBy(() -> service.subscribe(customerId, basic, JAN_20))
        .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("subscription_exists"));
    assertThat(service.subscribe(customerId, basic, FEB_1).segments()).hasSize(1);
  }

  @Test
  void customersApiAnswersLookups() {
    var sub = service.subscribe(customerId, pro, JAN_10);
    service.changePlan(sub.id(), basic, JAN_20);

    assertThat(customers.customerIdByExternalRef(externalRef)).contains(customerId);
    assertThat(customers.customerIdByExternalRef("nobody")).isEmpty();
    assertThat(customers.customerExists(customerId)).isTrue();
    assertThat(customers.customerExists(-1)).isFalse();

    assertThat(customers.activeSegmentAt(customerId, JAN_10.minusSeconds(1))).isEmpty();
    assertThat(customers.activeSegmentAt(customerId, JAN_10).orElseThrow().planVersionId()).isEqualTo(proV1);
    // boundary: the change instant belongs to the new segment
    assertThat(customers.activeSegmentAt(customerId, JAN_20).orElseThrow().planVersionId()).isEqualTo(basicV1);

    assertThat(customers.segmentsOverlapping(sub.id(), JAN_10, JAN_20)).hasSize(1);
    assertThat(customers.segmentsOverlapping(sub.id(), JAN_10, JAN_20.plusSeconds(1))).hasSize(2);
    assertThat(customers.segmentsOverlapping(sub.id(), JAN_20, FEB_1)).hasSize(1);
    assertThat(customers.subscription(sub.id()).segments()).hasSize(2);
  }
}
