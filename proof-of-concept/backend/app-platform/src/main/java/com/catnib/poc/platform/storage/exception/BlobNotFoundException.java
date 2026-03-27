package com.catnib.poc.platform.storage.exception;

import com.catnib.poc.platform.storage.model.BlobKey;

/** Exception thrown when a blob is not found. */
public class BlobNotFoundException extends StorageException {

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
}
