package com.catnib.poc.editor.dto.project;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Command for searching projects by name. */
@Schema(description = "Command to search projects by name")
public record SearchProjectsCommand(
    @Schema(description = "Search query for fuzzy name matching", example = "translation")
        @NotBlank(message = "Search query is required")
        @Size(min = 2, max = 100, message = "Query must be between 2 and 100 characters")
        String query) {}
