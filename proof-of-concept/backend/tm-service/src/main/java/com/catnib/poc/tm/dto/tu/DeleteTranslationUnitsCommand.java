package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.common.validation.MaxCollectionSize;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import java.util.Set;
import java.util.UUID;

/**
 * Command for deleting multiple translation units in a single transaction.
 *
 * <p>All specified IDs are deleted. Missing IDs are silently ignored.
 */
@Schema(description = "Command to delete multiple translation units")
public record DeleteTranslationUnitsCommand(
    @Schema(description = "IDs of translation units to delete")
        @NotEmpty(message = "At least one ID is required")
        @MaxCollectionSize(200)
        Set<UUID> ids) {}
