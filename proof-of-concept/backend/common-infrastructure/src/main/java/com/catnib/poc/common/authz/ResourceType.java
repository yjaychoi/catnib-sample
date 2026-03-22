package com.catnib.poc.common.authz;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/** Canonical resource identity shared across authz, invalidation, and realtime routing. */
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

  /** Resolves a canonical resource type from a proto enum with legacy string fallback. */
  public static ResourceType resolve(
      com.catnib.poc.contracts.types.ResourceType protoValue, @Nullable String legacyValue) {
    @Nullable ResourceType fromProto = fromProtoOrNull(protoValue);
    return fromProto != null ? fromProto : fromWireValue(legacyValue);
  }

  /** Maps a proto resource type into the common enum. */
  public static ResourceType fromProto(com.catnib.poc.contracts.types.ResourceType protoValue) {
    @Nullable ResourceType resolved = fromProtoOrNull(protoValue);
    if (resolved == null) {
      throw new IllegalArgumentException("Unknown proto resource type: " + protoValue);
    }
    return resolved;
  }

  /** Maps the common enum into the shared proto enum. */
  public com.catnib.poc.contracts.types.ResourceType toProto() {
    return switch (this) {
      case TRANSLATION_MEMORY -> com.catnib.poc.contracts.types.ResourceType.TRANSLATION_MEMORY;
      case PROJECT -> com.catnib.poc.contracts.types.ResourceType.PROJECT;
      case DOCUMENT -> com.catnib.poc.contracts.types.ResourceType.DOCUMENT;
    };
  }

  private static @Nullable ResourceType fromProtoOrNull(
      com.catnib.poc.contracts.types.ResourceType protoValue) {
    if (protoValue == null) {
      return null;
    }
    return switch (protoValue) {
      case TRANSLATION_MEMORY -> TRANSLATION_MEMORY;
      case PROJECT -> PROJECT;
      case DOCUMENT -> DOCUMENT;
      case RESOURCE_TYPE_UNSPECIFIED, UNRECOGNIZED -> null;
    };
  }
}
