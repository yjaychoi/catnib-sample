package com.catnib.poc.platform.authz;

import java.util.UUID;

/**
 * Service-local role binding for a concrete resource tuple.
 *
 * @param tenantId tenant owning the resource
 * @param resourceType canonical resource type
 * @param resourceId resource identifier
 * @param userId bound user
 * @param role granted role
 */
public record RoleBinding(
    UUID tenantId, ResourceType resourceType, UUID resourceId, UUID userId, ResourceRole role) {}
