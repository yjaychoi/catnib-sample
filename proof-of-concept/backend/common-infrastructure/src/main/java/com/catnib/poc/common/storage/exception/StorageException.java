package com.catnib.poc.common.storage.exception;

/** Base exception for storage operations. Represents a permanent failure. */
public class StorageException extends RuntimeException {
  public static final String ERROR_CODE = "STORAGE_ERROR";

  public StorageException(String message) {
    super(message);
  }

  public StorageException(String message, Throwable cause) {
    super(message, cause);
  }

  public String getErrorCode() {
    return ERROR_CODE;
  }
}
