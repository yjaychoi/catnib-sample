package com.catnib.poc.editor.api.rest.project;

import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.project.ListProjects;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@ProjectRestController
public class ListProjectsController {

  private final ListProjects listProjects;

  ListProjectsController(ListProjects listProjects) {
    this.listProjects = listProjects;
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
                array = @ArraySchema(schema = @Schema(implementation = ProjectSummary.class))))
  })
  @GetMapping
  List<ProjectSummary> list(
      @Parameter(
              description = "Filter projects by exact name match",
              example = "My Translation Project")
          @RequestParam(name = "name", required = false)
          String name) {
    return listProjects.execute(name);
  }
}
