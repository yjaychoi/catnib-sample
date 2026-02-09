package com.catnib.poc.editor.api.rest.project;

import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.common.security.RequireReadScope;
import com.catnib.poc.editor.dto.project.ListProjectsQuery;
import com.catnib.poc.editor.dto.project.ListProjectsQuery.ProjectSortField;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.project.ListProjects;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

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
  PageOf<ProjectSummary> list(
      @Parameter(description = "Starting index (0-based)", example = "0")
          @RequestParam(defaultValue = "0")
          int offset,
      @Parameter(description = "Maximum items per page (1-200)", example = "50")
          @RequestParam(defaultValue = "50")
          int limit,
      @Parameter(description = "Field to sort by", example = "NAME") @RequestParam(required = false)
          @Nullable ProjectSortField sort,
      @Parameter(description = "Sort direction", example = "ASC") @RequestParam(required = false)
          @Nullable SortDirection dir,
      @Parameter(description = "Search by name pattern", example = "translation")
          @RequestParam(required = false)
          @Nullable String search) {

    ListProjectsQuery query = new ListProjectsQuery(offset, limit, sort, dir, search);
    return listProjects.execute(query);
  }
}
