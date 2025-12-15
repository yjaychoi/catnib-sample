package com.catnib.poc.tm.dto.tm;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Command for searching translation memories by name. */
@Schema(description = "Command to search translation memories by name")
public record SearchTranslationMemoriesCommand(
    @Schema(description = "Search query for fuzzy name matching", example = "english")
        @NotBlank(message = "Search query is required")
        @Size(min = 2, max = 100, message = "Query must be between 2 and 100 characters")
        String query) {}
