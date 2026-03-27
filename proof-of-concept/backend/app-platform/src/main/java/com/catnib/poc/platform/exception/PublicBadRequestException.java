package com.catnib.poc.platform.exception;

/** Explicit public bad-request exception for deliberate 400 API responses. */
public class PublicBadRequestException extends RuntimeException {

  public static final String ERROR_CODE = "BAD_REQUEST";

  public PublicBadRequestException(String message) {
    super(message);
  }

  public PublicBadRequestException(String message, Throwable cause) {
    super(message, cause);
  }
}
