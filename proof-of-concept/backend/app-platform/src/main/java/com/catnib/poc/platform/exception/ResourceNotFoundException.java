package com.catnib.poc.platform.exception;

import java.util.UUID;

/**
 * Generic exception thrown when a requested resource is not found.
 *
 * <p>This replaces specific exceptions like ProjectNotFoundException or
 * TranslationMemoryNotFoundException.
 */
public class ResourceNotFoundException extends RuntimeException {

  /** Error code used in API error responses. */
  public static final String ERROR_CODE = "NOT_FOUND";

  public ResourceNotFoundException(String message) {
    super(message);
  }

  public ResourceNotFoundException(String resourceType, UUID id) {
    super("%s not found: %s".formatted(resourceType, id));
  }
}
