package com.catnib.poc.platform.storage.model;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Minimal cross-backend metadata for blobs.
 *
 * @param size Content length in bytes
 * @param contentType MIME type (nullable)
 * @param lastModified Last modification timestamp
 * @param etag Entity tag for conditional operations (nullable). When present, callers may treat it
 *     as the canonical validator for read and conditional-write flows.
 */
public record BlobMetadata(
    long size, @Nullable String contentType, Instant lastModified, @Nullable String etag) {

  public static BlobMetadata of(long size, @Nullable String contentType) {
    return new BlobMetadata(size, contentType, Instant.now(), null);
  }

  public static BlobMetadata of(long size, @Nullable String contentType, @Nullable String etag) {
    return new BlobMetadata(size, contentType, Instant.now(), etag);
  }
}
