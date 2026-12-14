package io.github.samiba10.billing.reconciliation.internal;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;

class ReconciliationJobTest {

  @Test
  void runsTheFullReport() {
    var service = mock(ReconciliationService.class);
    new ReconciliationJob(service).runAll();
    verify(service).runAll();
  }
}
