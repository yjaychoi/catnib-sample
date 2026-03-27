package com.catnib.poc.tm.domain.authz;

import com.catnib.poc.platform.authz.ResourceType;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** Composite identifier for translation-memory role-binding rows. */
public final class TranslationMemoryRoleBindingId implements Serializable {

  private UUID tenantId;
  private ResourceType resourceType;
  private UUID resourceId;
  private UUID userId;

  @SuppressWarnings("NullAway.Init")
  public TranslationMemoryRoleBindingId() {}

  public TranslationMemoryRoleBindingId(
      UUID tenantId, ResourceType resourceType, UUID resourceId, UUID userId) {
    this.tenantId = tenantId;
    this.resourceType = resourceType;
    this.resourceId = resourceId;
    this.userId = userId;
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof TranslationMemoryRoleBindingId that)) {
      return false;
    }
    return Objects.equals(tenantId, that.tenantId)
        && resourceType == that.resourceType
        && Objects.equals(resourceId, that.resourceId)
        && Objects.equals(userId, that.userId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(tenantId, resourceType, resourceId, userId);
  }
}
