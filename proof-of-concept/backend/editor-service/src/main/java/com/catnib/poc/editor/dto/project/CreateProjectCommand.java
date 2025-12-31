package com.catnib.poc.editor.dto.project;

import com.catnib.poc.editor.domain.project.Project;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Command for creating a new project.
 *
 * <p>This is a protocol-agnostic DTO with validation that can be used by REST (directly) or gRPC
 * (mapped from proto).
 */
@Schema(description = "Command to create a new project")
public record CreateProjectCommand(
    @Schema(description = "Name of the project", example = "My Translation Project")
        @NotBlank(message = "Project name is required")
        @Size(max = 255, message = "Project name must not exceed 255 characters")
        String name) {

  /** Converts this command to a domain entity. */
  public Project toEntity(UUID createdByUserId) {
    return new Project(name, createdByUserId);
  }
}

