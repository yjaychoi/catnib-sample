package com.catnib.poc.platform.authz;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Canonical public resource identity shared across authz, invalidation, and realtime routing.
 *
 * <p>The document-workbench split reserves public document ownership for editor-service. Internal
 * document-io-service auth roots must not extend this shared enum with competing public
 * document-like resource types during OKP1.
 */
public enum ResourceType {
  TRANSLATION_MEMORY,
  PROJECT,
  DOCUMENT;

  /** Returns the stable wire value used by legacy string-backed contracts and database columns. */
  public String wireValue() {
    return name();
  }

  /** Parses a legacy string-backed resource type. */
  public static ResourceType fromWireValue(@Nullable String value) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("Resource type must not be blank");
    }
    try {
      return ResourceType.valueOf(value.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Unknown resource type: " + value, e);
    }
  }

  /** Maps a proto resource type into the common enum. */
  public static ResourceType fromProto(com.catnib.poc.contracts.types.ResourceType protoValue) {
    if (protoValue == null) {
      throw new IllegalArgumentException("Resource type is required");
    }
    return switch (protoValue) {
      case TRANSLATION_MEMORY -> TRANSLATION_MEMORY;
      case PROJECT -> PROJECT;
      case DOCUMENT -> DOCUMENT;
      case RESOURCE_TYPE_UNSPECIFIED, UNRECOGNIZED ->
          throw new IllegalArgumentException("Unknown proto resource type: " + protoValue);
    };
  }

  /** Maps the common enum into the shared proto enum. */
  public com.catnib.poc.contracts.types.ResourceType toProto() {
    return switch (this) {
      case TRANSLATION_MEMORY -> com.catnib.poc.contracts.types.ResourceType.TRANSLATION_MEMORY;
      case PROJECT -> com.catnib.poc.contracts.types.ResourceType.PROJECT;
      case DOCUMENT -> com.catnib.poc.contracts.types.ResourceType.DOCUMENT;
    };
  }
}
