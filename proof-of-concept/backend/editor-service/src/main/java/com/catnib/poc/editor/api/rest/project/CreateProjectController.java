package com.catnib.poc.editor.api.rest.project;

import com.catnib.poc.common.web.ErrorResponse;
import com.catnib.poc.editor.dto.project.CreateProjectCommand;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.project.CreateProject;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;

@ProjectRestController
public class CreateProjectController {

  private final CreateProject createProject;

  CreateProjectController(CreateProject createProject) {
    this.createProject = createProject;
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
                schema = @Schema(implementation = ProjectSummary.class))),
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
  ProjectSummary create(@RequestBody @Valid CreateProjectCommand command) {
    return createProject.execute(command);
  }
}
