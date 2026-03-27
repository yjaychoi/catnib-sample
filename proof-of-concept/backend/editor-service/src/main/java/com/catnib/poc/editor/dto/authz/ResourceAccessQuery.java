package com.catnib.poc.editor.dto.authz;

import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceType;

/**
 * Query for checking resource access authorization in editor-service.
 *
 * @param userId requesting user id
 * @param tenantId requesting tenant id
 * @param resourceType target resource type
 * @param resourceId target resource id
 * @param action requested action
 */
public record ResourceAccessQuery(
    String userId,
    String tenantId,
    ResourceType resourceType,
    String resourceId,
    ResourceAction action) {}
