package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.platform.validation.MaxCollectionSize;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import java.util.Set;
import java.util.UUID;

@Schema(
    description =
        "Command to delete multiple translation units. All IDs must exist under the path translation memory; otherwise the request fails with 404.")
public record DeleteTranslationUnitsCommand(
    @Schema(
            description =
                "IDs of translation units to delete. Every ID must belong to the path translation memory.")
        @NotEmpty(message = "At least one ID is required")
        @MaxCollectionSize(200)
        Set<UUID> ids) {}
