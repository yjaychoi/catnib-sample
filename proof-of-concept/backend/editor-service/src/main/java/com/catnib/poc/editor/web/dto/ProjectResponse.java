package com.catnib.poc.editor.web.dto;

import com.catnib.poc.editor.domain.Project;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Response DTO for project data.
 *
 * @param id the unique project identifier
 * @param name the project name
 * @param createdAt when the project was created
 */
@Schema(description = "Project data returned from the API")
public record ProjectResponse(
    @Schema(
            description = "Unique project identifier",
            example = "550e8400-e29b-41d4-a716-446655440000")
        UUID id,
    @Schema(description = "Name of the project", example = "My Translation Project") String name,
    @Schema(description = "When the project was created", example = "2024-01-15T10:30:00Z")
        @Nullable Instant createdAt) {

  /** Example instance for OpenAPI documentation - compile-time safe. */
  public static final ProjectResponse EXAMPLE =
      new ProjectResponse(
          UUID.fromString("550e8400-e29b-41d4-a716-446655440000"),
          "My Translation Project",
          Instant.parse("2024-01-15T10:30:00Z"));

  /** Creates a response from a domain entity. */
  public static ProjectResponse fromEntity(Project entity) {
    return new ProjectResponse(entity.getId(), entity.getName(), entity.getCreatedAt());
  }
}
