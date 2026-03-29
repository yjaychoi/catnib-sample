package com.catnib.poc.platform.exception;

import com.catnib.poc.platform.web.RestPublicError;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * Generic exception thrown when a requested resource is not found.
 *
 * <p>This replaces specific exceptions like ProjectNotFoundException or
 * TranslationMemoryNotFoundException.
 */
@RestPublicError(
    code = "NOT_FOUND",
    status = HttpStatus.NOT_FOUND,
    description = "Resource not found",
    defaultMessage = "Resource not found",
    exampleMessage = "TranslationMemory not found: 123e4567-e89b-12d3-a456-426614174000")
public class ResourceNotFoundException extends RuntimeException {

  public ResourceNotFoundException(String message) {
    super(message);
  }

  public ResourceNotFoundException(String resourceType, UUID id) {
    super("%s not found: %s".formatted(resourceType, id));
  }
}
