package com.catnib.poc.common.storage.exception;

import com.catnib.poc.common.storage.model.BlobKey;

/** Exception thrown when ETag precondition fails in conditional write. */
public class EtagMismatchException extends StorageException {
  public static final String ERROR_CODE = "ETAG_MISMATCH";

  private final BlobKey key;
  private final String expectedEtag;

  public EtagMismatchException(BlobKey key, String expectedEtag) {
    super("ETag mismatch for blob: " + key.value() + ", expected: " + expectedEtag);
    this.key = key;
    this.expectedEtag = expectedEtag;
  }

  public BlobKey getKey() {
    return key;
  }

  public String getExpectedEtag() {
    return expectedEtag;
  }

  @Override
  public String getErrorCode() {
    return ERROR_CODE;
  }
}
