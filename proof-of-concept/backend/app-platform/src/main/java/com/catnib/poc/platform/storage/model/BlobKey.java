package com.catnib.poc.platform.storage.model;

import java.util.Objects;

/**
 * Opaque blob key with validation.
 *
 * <p>Keys use '/' as namespace delimiter but are NOT file paths. Recommended patterns:
 *
 * <ul>
 *   <li>tenants/{tenantId}/projects/{projectId}/imports/{uuid}
 *   <li>blobs/sha256/{hash} (content-addressed)
 * </ul>
 *
 * <p>Reserved URI characters remain valid opaque key data. Transport adapters that surface keys in
 * URLs must encode them rather than narrowing blob-key validity here.
 */
public record BlobKey(String value) {
  public BlobKey {
    Objects.requireNonNull(value, "key must not be null");
    if (value.isBlank()) {
      throw new IllegalArgumentException("key must not be blank");
    }
    if (value.contains("..")) {
      throw new IllegalArgumentException("key must not contain '..'");
    }
    if (value.contains("\\")) {
      throw new IllegalArgumentException("key must not contain backslash");
    }
    if (value.startsWith("/")) {
      throw new IllegalArgumentException("key must not start with '/'");
    }
  }

  public static BlobKey of(String value) {
    return new BlobKey(value);
  }
}
