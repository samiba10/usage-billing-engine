package io.github.samiba10.billing.invoicing.internal;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class SchedulingTest {

  @Test
  void closesWhatIsDueAtTheClocksNow() {
    var closer = mock(PeriodCloser.class);
    var now = Instant.parse("2027-02-02T00:00:00Z");
    new Scheduling(closer, Clock.fixed(now, ZoneOffset.UTC)).closeDuePeriods();
    verify(closer).closeDue(now);
  }
}
