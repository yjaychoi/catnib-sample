package com.catnib.poc.common.storage.exception;

import com.catnib.poc.common.storage.model.BlobKey;

/** Exception thrown when a blob is not found. */
public class BlobNotFoundException extends StorageException {
  public static final String ERROR_CODE = "BLOB_NOT_FOUND";

  private final BlobKey key;

  public BlobNotFoundException(BlobKey key) {
    super("Blob not found: " + key.value());
    this.key = key;
  }

  public BlobNotFoundException(BlobKey key, Throwable cause) {
    super("Blob not found: " + key.value(), cause);
    this.key = key;
  }

  public BlobKey getKey() {
    return key;
  }

  @Override
  public String getErrorCode() {
    return ERROR_CODE;
  }
}
