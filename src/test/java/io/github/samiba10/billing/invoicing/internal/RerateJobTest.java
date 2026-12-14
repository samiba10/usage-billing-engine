package io.github.samiba10.billing.invoicing.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.samiba10.billing.invoicing.InvoiceView;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class RerateJobTest {

  @Test
  void reratesEveryCandidateAndKeepsGoingPastAFailure() {
    var service = mock(RerateService.class);
    when(service.periodsNeedingRerate()).thenReturn(List.of(1L, 2L, 3L));
    when(service.rerate(1L)).thenThrow(new ArithmeticException("overflow"));
    when(service.rerate(2L)).thenReturn(Optional.of(mock(InvoiceView.class)));
    when(service.rerate(3L)).thenReturn(Optional.empty());

    var invoicing = new InvoicingService(null, null, service, null, null, null, null);

    assertEquals(1, new RerateJob(invoicing).rerateAll());
    verify(service).rerate(3L);
  }
}
