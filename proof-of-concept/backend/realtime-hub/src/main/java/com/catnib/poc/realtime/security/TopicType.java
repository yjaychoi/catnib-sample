package com.catnib.poc.realtime.security;

import com.catnib.poc.common.event.ResourceTypes;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Registry of STOMP topic types for authorization.
 *
 * <p>Replaces fragile regex-based topic parsing with type-safe enum matching. Maps topic path
 * prefixes to their corresponding resource types for authorization checks.
 */
public enum TopicType {
  /** Translation Memory topics: /topic/tm/{tmId} */
  TRANSLATION_MEMORY("tm", ResourceTypes.TRANSLATION_MEMORY),

  /** Project topics: /topic/project/{projectId} */
  PROJECT("project", ResourceTypes.PROJECT),

  /** Document topics: /topic/document/{documentId} */
  DOCUMENT("document", ResourceTypes.DOCUMENT);

  private static final String TOPIC_PREFIX = "/topic/";

  private final String pathPrefix;
  private final String resourceType;

  TopicType(String pathPrefix, String resourceType) {
    this.pathPrefix = pathPrefix;
    this.resourceType = resourceType;
  }

  /** The path segment after /topic/ (e.g., "tm" for /topic/tm/{id}). */
  public String pathPrefix() {
    return pathPrefix;
  }

  /** The resource type for authorization checks (from {@link ResourceTypes}). */
  public String resourceType() {
    return resourceType;
  }

  /**
   * Parses a STOMP destination into topic info.
   *
   * <p>Only simple resource IDs are supported (no nested paths). For example, {@code
   * /topic/tm/123-456-789} is valid, but {@code /topic/tm/123/456} is not.
   *
   * <p>Resource IDs must be valid UUIDs. Invalid UUIDs like {@code not-a-uuid} are rejected to
   * prevent cryptic authorization errors downstream.
   *
   * @param destination the full destination (e.g., "/topic/tm/123-456-789")
   * @return parsed info if destination matches a known topic pattern, empty otherwise
   */
  public static Optional<TopicInfo> parse(@Nullable String destination) {
    if (destination == null || !destination.startsWith(TOPIC_PREFIX)) {
      return Optional.empty();
    }
    String path = destination.substring(TOPIC_PREFIX.length());
    for (TopicType type : values()) {
      String prefix = type.pathPrefix + "/";
      if (path.startsWith(prefix)) {
        String resourceId = path.substring(prefix.length());
        // Reject nested paths (resource ID cannot contain slashes)
        // Reject invalid UUIDs (prevents downstream errors)
        if (!resourceId.isEmpty() && !resourceId.contains("/") && isValidUuid(resourceId)) {
          return Optional.of(new TopicInfo(type, resourceId));
        }
      }
    }
    return Optional.empty();
  }

  /**
   * Validates that a string is a valid UUID format.
   *
   * @param value the string to validate
   * @return true if the string is a valid UUID, false otherwise
   */
  private static boolean isValidUuid(String value) {
    try {
      UUID.fromString(value);
      return true;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  /**
   * Parsed topic information.
   *
   * @param type the topic type enum
   * @param resourceId the extracted resource ID
   */
  public record TopicInfo(TopicType type, String resourceId) {}
}
