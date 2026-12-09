package io.github.samiba10.billing.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;

class GlobalExceptionHandlerTest {

  private static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");
  private final GlobalExceptionHandler handler =
      new GlobalExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC));

  @Test
  void overflowIs422AmountOverflow() {
    var response = handler.overflow(new ArithmeticException("long overflow"));
    assertThat(response.getStatusCode().value()).isEqualTo(422);
    assertThat(response.getBody())
        .isEqualTo(new ApiError("amount_overflow", "Amount is too large to compute exactly", NOW));
  }

  @Test
  void domainExceptionUsesItsOwnCodeAndStatus() {
    var response =
        handler.domain(new DomainException("change_in_closed_period", 422, "Period is closed"));
    assertThat(response.getStatusCode().value()).isEqualTo(422);
    assertThat(response.getBody())
        .isEqualTo(new ApiError("change_in_closed_period", "Period is closed", NOW));
  }

  @Test
  void validationErrorIs400ValidationFailed() {
    var response = handler.constraintViolation(new ConstraintViolationException("quantity: must be >= 0", Set.of()));
    assertThat(response.getStatusCode().value()).isEqualTo(400);
    assertThat(response.getBody().code()).isEqualTo("validation_failed");
    assertThat(response.getBody().timestamp()).isEqualTo(NOW);
  }
}
