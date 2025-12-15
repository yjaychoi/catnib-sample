package com.catnib.poc.editor.web;

import com.catnib.poc.common.web.ErrorResponse;
import com.catnib.poc.editor.domain.Project;
import com.catnib.poc.editor.domain.ProjectRepository;
import com.catnib.poc.editor.domain.ProjectSpecifications;
import com.catnib.poc.editor.web.dto.ProjectRequest;
import com.catnib.poc.editor.web.dto.ProjectResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for managing {@link Project} entities.
 *
 * <p>Provides endpoints for creating and listing projects with optional filtering.
 */
@RestController
@RequestMapping("/api/v1/projects")
@Tag(name = "Projects", description = "Project management operations")
public class ProjectController {

  private final ProjectRepository repository;

  ProjectController(ProjectRepository repository) {
    this.repository = repository;
  }

  @Operation(
      operationId = "getApiV1Projects",
      summary = "List all projects",
      description =
          "Retrieves all projects. Optionally filter by exact name match using the 'name' query parameter.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Successfully retrieved projects",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                array = @ArraySchema(schema = @Schema(implementation = ProjectResponse.class))))
  })
  @GetMapping
  List<ProjectResponse> list(
      @Parameter(
              description = "Filter projects by exact name match",
              example = "My Translation Project")
          @RequestParam(name = "name", required = false)
          String name) {
    Specification<Project> spec = null;
    if (name != null && !name.isBlank()) {
      spec = Specification.where(ProjectSpecifications.nameEquals(name));
    }
    List<Project> entities = spec == null ? repository.findAll() : repository.findAll(spec);
    return entities.stream().map(ProjectResponse::fromEntity).toList();
  }

  @Operation(
      operationId = "createApiV1Project",
      summary = "Create a new project",
      description = "Creates a new project with the specified name.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "201",
        description = "Project created successfully",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ProjectResponse.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid request - validation failed",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  ProjectResponse create(@RequestBody @Valid ProjectRequest request) {
    Project entity = repository.save(request.toEntity());
    return ProjectResponse.fromEntity(entity);
  }
}
