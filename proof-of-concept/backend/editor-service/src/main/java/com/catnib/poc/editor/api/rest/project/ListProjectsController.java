package com.catnib.poc.editor.api.rest.project;

import com.catnib.poc.editor.dto.project.ListProjectsQuery;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.project.ListProjects;
import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.security.RequireReadScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;

/** Controller for listing projects with offset pagination. */
@ProjectRestController
public class ListProjectsController {

  private final ListProjects listProjects;

  ListProjectsController(ListProjects listProjects) {
    this.listProjects = listProjects;
  }

  @Operation(
      operationId = "getProjects",
      summary = "List projects",
      description =
          "Lists all projects with offset pagination. Supports sorting and filtering by name.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved projects")
  @GetMapping
  @RequireReadScope
  PageOf<ProjectSummary> list(@ParameterObject @Valid ListProjectsQuery query) {
    return listProjects.execute(query);
  }
}
