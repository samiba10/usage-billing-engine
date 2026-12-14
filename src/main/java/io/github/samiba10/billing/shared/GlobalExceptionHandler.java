package io.github.samiba10.billing.shared;

import jakarta.validation.ConstraintViolationException;
import java.time.Clock;
import java.time.Instant;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Maps exceptions to {@link ApiError} responses. Overflow is a 422, never a 500 or a wrapped number. */
@RestControllerAdvice
public class GlobalExceptionHandler {

  private final Clock clock;

  public GlobalExceptionHandler(Clock clock) {
    this.clock = clock;
  }

  @ExceptionHandler(ArithmeticException.class)
  public ResponseEntity<ApiError> overflow(ArithmeticException e) {
    return error(HttpStatus.UNPROCESSABLE_CONTENT.value(), "amount_overflow", "Amount is too large to compute exactly");
  }

  @ExceptionHandler(DomainException.class)
  public ResponseEntity<ApiError> domain(DomainException e) {
    return error(e.status(), e.code(), e.getMessage());
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ApiError> invalidBody(MethodArgumentNotValidException e) {
    String message =
        e.getBindingResult().getFieldErrors().stream()
            .map(f -> f.getField() + ": " + f.getDefaultMessage())
            .collect(Collectors.joining("; "));
    return error(HttpStatus.BAD_REQUEST.value(), "validation_failed", message);
  }

  /** Malformed JSON, or a value of the wrong type (e.g. an unknown enum constant). */
  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<ApiError> unreadableBody(HttpMessageNotReadableException e) {
    return error(HttpStatus.BAD_REQUEST.value(), "validation_failed", "Request body is not valid JSON for this endpoint");
  }

  /** A path or query parameter of the wrong type, e.g. an unknown enum value in {@code ?status=}. */
  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<ApiError> typeMismatch(MethodArgumentTypeMismatchException e) {
    return error(HttpStatus.BAD_REQUEST.value(), "validation_failed", "Invalid value for parameter " + e.getName());
  }

  /** A required query parameter is missing, e.g. {@code to} in a usage range. */
  @ExceptionHandler(MissingServletRequestParameterException.class)
  public ResponseEntity<ApiError> missingParameter(MissingServletRequestParameterException e) {
    return error(HttpStatus.BAD_REQUEST.value(), "validation_failed", "Missing parameter " + e.getParameterName());
  }

  @ExceptionHandler(ConstraintViolationException.class)
  public ResponseEntity<ApiError> constraintViolation(ConstraintViolationException e) {
    return error(HttpStatus.BAD_REQUEST.value(), "validation_failed", e.getMessage());
  }

  private ResponseEntity<ApiError> error(int status, String code, String message) {
    return ResponseEntity.status(status).body(new ApiError(code, message, Instant.now(clock)));
  }
}
