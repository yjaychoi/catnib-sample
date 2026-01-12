package com.catnib.poc.common.event;

/**
 * Resource type constants for authorization checks.
 *
 * <p>Used when checking if a user can access a resource via gRPC AuthorizationService. These are
 * NOT event types - multiple event types can relate to one resource type (e.g., TU
 * created/updated/deleted all authorize against {@link #TRANSLATION_MEMORY}).
 *
 * @see EventTopics for event topic naming
 */
public final class ResourceTypes {

  /** Translation Memory resources (TMs containing translation units). */
  public static final String TRANSLATION_MEMORY = "TRANSLATION_MEMORY";

  /** Document resources (source documents being translated). */
  public static final String DOCUMENT = "DOCUMENT";

  /** Project resources (containers for documents and TMs). */
  public static final String PROJECT = "PROJECT";

  private ResourceTypes() {
    // Utility class - prevent instantiation
  }
}
