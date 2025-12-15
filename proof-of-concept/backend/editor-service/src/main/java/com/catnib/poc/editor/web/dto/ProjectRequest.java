package com.catnib.poc.editor.web.dto;

import com.catnib.poc.editor.domain.Project;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request DTO for creating a project.
 *
 * @param name the project name
 */
@Schema(description = "Request payload for creating a new project")
public record ProjectRequest(
    @Schema(description = "Name of the project", example = "My Translation Project")
        @NotBlank(message = "Project name is required")
        @Size(max = 255, message = "Project name must not exceed 255 characters")
        String name) {

  /** Example instance for OpenAPI documentation - compile-time safe. */
  public static final ProjectRequest EXAMPLE = new ProjectRequest("My Translation Project");

  /** Converts this request to a domain entity. */
  public Project toEntity() {
    return new Project(name);
  }
}
