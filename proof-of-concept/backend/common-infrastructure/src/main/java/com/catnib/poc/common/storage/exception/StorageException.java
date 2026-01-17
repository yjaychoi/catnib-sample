package com.catnib.poc.common.storage.exception;

/** Base exception for storage operations. Represents a permanent failure. */
public class StorageException extends RuntimeException {

  public StorageException(String message) {
    super(message);
  }

  public StorageException(String message, Throwable cause) {
    super(message, cause);
  }
}
