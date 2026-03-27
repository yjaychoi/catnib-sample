package com.catnib.poc.platform.storage.exception;

/** Exception thrown when access to a blob is denied. */
public class StorageAccessDeniedException extends StorageException {

  public StorageAccessDeniedException(String message) {
    super(message);
  }

  public StorageAccessDeniedException(String message, Throwable cause) {
    super(message, cause);
  }
}
