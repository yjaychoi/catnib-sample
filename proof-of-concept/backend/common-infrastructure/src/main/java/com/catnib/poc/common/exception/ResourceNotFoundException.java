package com.catnib.poc.common.exception;

/**
 * Generic exception thrown when a requested resource is not found.
 *
 * <p>This replaces specific exceptions like ProjectNotFoundException or
 * TranslationMemoryNotFoundException.
 */
public class ResourceNotFoundException extends RuntimeException {

  public ResourceNotFoundException(String message) {
    super(message);
  }
}
