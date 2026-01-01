package com.catnib.poc.common.storage.exception;

/** Exception thrown when access to a blob is denied. */
public class StorageAccessDeniedException extends StorageException {
  public static final String ERROR_CODE = "STORAGE_ACCESS_DENIED";

  public StorageAccessDeniedException(String message) {
    super(message);
  }

  public StorageAccessDeniedException(String message, Throwable cause) {
    super(message, cause);
  }

  @Override
  public String getErrorCode() {
    return ERROR_CODE;
  }
}
