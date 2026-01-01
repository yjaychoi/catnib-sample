package com.catnib.poc.common.storage.exception;

import com.catnib.poc.common.storage.model.BlobKey;

/** Exception thrown when a blob already exists and conditional write fails. */
public class BlobAlreadyExistsException extends StorageException {
  public static final String ERROR_CODE = "BLOB_ALREADY_EXISTS";

  private final BlobKey key;

  public BlobAlreadyExistsException(BlobKey key) {
    super("Blob already exists: " + key.value());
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
