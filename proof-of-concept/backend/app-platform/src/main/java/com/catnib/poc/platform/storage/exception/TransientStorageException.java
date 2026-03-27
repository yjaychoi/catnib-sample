package com.catnib.poc.platform.storage.exception;

/** Exception thrown for transient storage failures that may succeed on retry. */
public class TransientStorageException extends StorageException {

  public TransientStorageException(String message) {
    super(message);
  }

  public TransientStorageException(String message, Throwable cause) {
    super(message, cause);
  }
}
