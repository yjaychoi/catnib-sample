package com.catnib.poc.tm.dto.authz;

import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceType;

/**
 * Query for checking translation-memory resource access authorization.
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
