package com.catnib.poc.common.storage.exception;

/** Exception thrown for transient storage failures that may succeed on retry. */
public class TransientStorageException extends StorageException {
  public static final String ERROR_CODE = "TRANSIENT_STORAGE_ERROR";

  public TransientStorageException(String message) {
    super(message);
  }

  public TransientStorageException(String message, Throwable cause) {
    super(message, cause);
  }

  @Override
  public String getErrorCode() {
    return ERROR_CODE;
  }
}
