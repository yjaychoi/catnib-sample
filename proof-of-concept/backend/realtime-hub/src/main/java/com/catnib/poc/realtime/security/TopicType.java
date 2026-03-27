package com.catnib.poc.realtime.security;

import com.catnib.poc.platform.authz.ResourceType;

/** Category metadata for registry-owned realtime routes. */
public enum TopicType {
  /** Translation Memory topics: /topic/tm/{tmId} */
  TRANSLATION_MEMORY("tm", ResourceType.TRANSLATION_MEMORY),

  /** Project topics: /topic/project/{projectId} */
  PROJECT("project", ResourceType.PROJECT),

  /** Document topics: /topic/document/{documentId} */
  DOCUMENT("document", ResourceType.DOCUMENT);

  private final String pathPrefix;
  private final ResourceType resourceType;

  TopicType(String pathPrefix, ResourceType resourceType) {
    this.pathPrefix = pathPrefix;
    this.resourceType = resourceType;
  }

  /** The path segment after /topic/ (e.g., "tm" for /topic/tm/{id}). */
  public String pathPrefix() {
    return pathPrefix;
  }

  /** The canonical resource type for authorization checks. */
  public ResourceType resourceType() {
    return resourceType;
  }
}
