package com.catnib.poc.realtime.security;

import com.catnib.poc.common.event.ResourceTypes;

/** Category metadata for registry-owned realtime routes. */
public enum TopicType {
  /** Translation Memory topics: /topic/tm/{tmId} */
  TRANSLATION_MEMORY("tm", ResourceTypes.TRANSLATION_MEMORY),

  /** Project topics: /topic/project/{projectId} */
  PROJECT("project", ResourceTypes.PROJECT),

  /** Document topics: /topic/document/{documentId} */
  DOCUMENT("document", ResourceTypes.DOCUMENT);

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
}
