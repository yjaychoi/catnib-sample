package com.catnib.poc.tm.dto.authz;

import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.authz.ResourceType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Query for checking resource access authorization.
 *
 * <p>This is a protocol-agnostic DTO with validation that can be used by REST (directly) or gRPC
 * (mapped from proto).
 */
@Schema(description = "Query to check if a user can access a resource")
public record ResourceAccessQuery(
    @Schema(description = "ID of the user requesting access") @NotBlank String userId,
    @Schema(description = "ID of the tenant the user belongs to") @NotBlank String tenantId,
    @Schema(description = "Type of resource (e.g., TRANSLATION_MEMORY, DOCUMENT)") @NotBlank
        ResourceType resourceType,
    @Schema(description = "ID of the resource being accessed") @NotBlank String resourceId,
    @Schema(description = "Action being authorized") ResourceAction action) {}
