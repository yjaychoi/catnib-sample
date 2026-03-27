package com.catnib.poc.platform.storage.exception;

import com.catnib.poc.platform.storage.model.BlobKey;

/** Exception thrown when a blob already exists and conditional write fails. */
public class BlobAlreadyExistsException extends StorageException {

  private final BlobKey key;

  public BlobAlreadyExistsException(BlobKey key) {
    super("Blob already exists: " + key.value());
    this.key = key;
  }

  public BlobKey getKey() {
    return key;
  }
}
