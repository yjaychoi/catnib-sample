package com.catnib.poc.common.authz;

import java.util.UUID;

/**
 * Service-local role binding for a concrete resource tuple.
 *
 * @param tenantId tenant owning the resource
 * @param resourceType resource type constant (for example, TRANSLATION_MEMORY)
 * @param resourceId resource identifier
 * @param userId bound user
 * @param role granted role
 */
public record RoleBinding(
    UUID tenantId, String resourceType, UUID resourceId, UUID userId, ResourceRole role) {}
