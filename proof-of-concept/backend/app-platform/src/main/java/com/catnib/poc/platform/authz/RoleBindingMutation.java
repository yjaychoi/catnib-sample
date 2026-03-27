package com.catnib.poc.platform.authz;

import java.util.UUID;

/**
 * Mutation payload for upserting a role binding.
 *
 * @param tenantId tenant owning the resource
 * @param resourceType resource type
 * @param resourceId resource identifier
 * @param userId user identifier
 * @param role bound role
 */
public record RoleBindingMutation(
    UUID tenantId, ResourceType resourceType, UUID resourceId, UUID userId, ResourceRole role) {}
