package com.catnib.poc.editor.dto.authz;

import com.catnib.poc.common.authz.ResourceAction;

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
    String resourceType,
    String resourceId,
    ResourceAction action) {}
