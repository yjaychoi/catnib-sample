package com.catnib.poc.editor.dto.project;

import com.catnib.poc.editor.domain.project.Project;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Summary view of a project for API responses.
 *
 * <p>This is an embeddable DTO that can be included in other response DTOs.
 */
@Schema(description = "Project summary")
public record ProjectSummary(
    @Schema(
            description = "Unique project identifier",
            example = "550e8400-e29b-41d4-a716-446655440000")
        UUID id,
    @Schema(description = "Name of the project", example = "My Translation Project") String name,
    @Schema(
            description = "User ID of the project creator",
            example = "00000000-0000-0000-0000-000000000001")
        UUID createdByUserId,
    @Schema(
            description = "User ID of the user who last updated the project",
            example = "00000000-0000-0000-0000-000000000001")
        UUID updatedByUserId,
    @Schema(description = "When the project was created", example = "2024-01-15T10:30:00Z")
        @Nullable Instant createdAt,
    @Schema(description = "When the project was last updated", example = "2024-01-16T14:45:00Z")
        @Nullable Instant updatedAt) {

  /** Creates a summary from a domain entity. */
  public static ProjectSummary from(Project entity) {
    return new ProjectSummary(
        entity.getId(),
        entity.getName(),
        entity.getCreatedByUserId(),
        entity.getUpdatedByUserId(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }
}

