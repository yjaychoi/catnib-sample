package com.catnib.poc.platform.exception;

import com.catnib.poc.platform.web.RestPublicError;
import org.springframework.http.HttpStatus;

/** Explicit public bad-request exception for deliberate 400 API responses. */
@RestPublicError(
    code = "BAD_REQUEST",
    status = HttpStatus.BAD_REQUEST,
    description = "Bad request",
    defaultMessage = "Invalid request",
    exampleMessage = "Invalid request")
public class PublicBadRequestException extends RuntimeException {

  public PublicBadRequestException(String message) {
    super(message);
  }

  public PublicBadRequestException(String message, Throwable cause) {
    super(message, cause);
  }
}
