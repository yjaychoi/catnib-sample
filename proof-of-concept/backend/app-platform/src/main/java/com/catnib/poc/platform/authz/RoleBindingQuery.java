package com.catnib.poc.platform.authz;

import java.util.UUID;

/**
 * Query key for locating a single user binding under a resource tuple.
 *
 * @param tenantId tenant owning the resource
 * @param resourceType resource type
 * @param resourceId resource identifier
 * @param userId user identifier
 */
public record RoleBindingQuery(
    UUID tenantId, ResourceType resourceType, UUID resourceId, UUID userId) {}
