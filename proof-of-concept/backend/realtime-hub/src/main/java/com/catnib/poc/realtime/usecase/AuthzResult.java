package com.catnib.poc.realtime.usecase;

/**
 * Result of an authorization check, distinguishing between denial and errors.
 *
 * <p>This allows callers to differentiate between:
 *
 * <ul>
 *   <li>{@link ResultType#ALLOWED} - Authorization granted
 *   <li>{@link ResultType#DENIED} - Authorization explicitly denied (user lacks access)
 *   <li>{@link ResultType#ERROR} - Authorization check failed due to service error (gRPC
 *       unavailable, timeout, etc.)
 * </ul>
 *
 * <p>Only {@code ALLOWED} and {@code DENIED} results should be cached. {@code ERROR} results should
 * not be cached to allow retry on transient failures.
 */
public record AuthzResult(boolean allowed, String reason, ResultType type) {

  public enum ResultType {
    /** Authorization granted. */
    ALLOWED,
    /** Authorization explicitly denied (user lacks access to resource). */
    DENIED,
    /** Authorization check failed due to service error (gRPC unavailable, timeout, etc.). */
    ERROR
  }

  /**
   * Creates an ALLOWED result.
   *
   * @return authorization result indicating access is granted
   */
  public static AuthzResult allow() {
    return new AuthzResult(true, "", ResultType.ALLOWED);
  }

  /**
   * Creates a DENIED result.
   *
   * @param reason explanation for denial (for logging/debugging)
   * @return authorization result indicating access is denied
   */
  public static AuthzResult deny(String reason) {
    return new AuthzResult(false, reason, ResultType.DENIED);
  }

  /**
   * Creates an ERROR result.
   *
   * @param reason explanation of the error (for logging/debugging)
   * @return authorization result indicating service error
   */
  public static AuthzResult error(String reason) {
    return new AuthzResult(false, reason, ResultType.ERROR);
  }

  /**
   * Checks if this result represents a service error.
   *
   * @return true if this is an ERROR result
   */
  public boolean isError() {
    return type == ResultType.ERROR;
  }
}
