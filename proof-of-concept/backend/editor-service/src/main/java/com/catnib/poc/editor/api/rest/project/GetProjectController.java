package com.catnib.poc.editor.api.rest.project;

import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.project.GetProject;
import com.catnib.poc.platform.security.RequireReadScope;
import com.catnib.poc.platform.web.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@ProjectRestController
public class GetProjectController {

  private final GetProject getProject;

  GetProjectController(GetProject getProject) {
    this.getProject = getProject;
  }

  @Operation(
      operationId = "getProject",
      summary = "Get a project by ID",
      description = "Retrieves a single project by its unique identifier.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Successfully retrieved project"),
    @ApiResponse(
        responseCode = "403",
        description = "Caller is not authorized to read this project",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "404",
        description = "Project not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @GetMapping("/{id}")
  @RequireReadScope
  ProjectSummary get(
      @Parameter(description = "Project ID", example = "550e8400-e29b-41d4-a716-446655440000")
          @PathVariable
          UUID id) {
    return getProject.execute(id);
  }
}
