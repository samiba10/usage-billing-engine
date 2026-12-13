package io.github.samiba10.billing.shared;

/** A business rule was broken. Mapped to {@link ApiError} with this code and HTTP status. */
public class DomainException extends RuntimeException {

  private final String code;
  private final int status;

  public DomainException(String code, int status, String message) {
    super(message);
    this.code = code;
    this.status = status;
  }

  public String code() {
    return code;
  }

  public int status() {
    return status;
  }
}
