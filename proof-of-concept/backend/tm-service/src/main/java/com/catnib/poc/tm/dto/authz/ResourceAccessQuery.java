package com.catnib.poc.tm.dto.authz;

import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Query to check if a user can access a resource")
public record ResourceAccessQuery(
    @Schema(description = "ID of the user requesting access") @NotBlank String userId,
    @Schema(description = "ID of the tenant the user belongs to") @NotBlank String tenantId,
    @Schema(description = "Type of resource (e.g., TRANSLATION_MEMORY, DOCUMENT)") @NotBlank
        ResourceType resourceType,
    @Schema(description = "ID of the resource being accessed") @NotBlank String resourceId,
    @Schema(description = "Action being authorized") ResourceAction action) {}
