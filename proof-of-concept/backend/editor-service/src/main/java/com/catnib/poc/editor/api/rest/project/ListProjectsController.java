package com.catnib.poc.editor.api.rest.project;

import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.editor.dto.project.ListProjectsQuery;
import com.catnib.poc.editor.dto.project.ListProjectsQuery.ProjectSortField;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.project.ListProjects;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Controller for listing projects with keyset pagination. */
@ProjectRestController
public class ListProjectsController {

  private final ListProjects listProjects;

  ListProjectsController(ListProjects listProjects) {
    this.listProjects = listProjects;
  }

  @Operation(
      operationId = "getApiV1Projects",
      summary = "List projects",
      description =
          "Lists all projects with keyset pagination. Supports sorting, filtering by name,"
              + " and cursor-based navigation for efficient scrolling through large result sets.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Successfully retrieved projects",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ProjectSeekPage.class)))
  })
  @GetMapping
  SeekPage<ProjectSummary> list(
      @Parameter(description = "Field to sort by", example = "NAME") @RequestParam(required = false)
          @Nullable ProjectSortField sort,
      @Parameter(description = "Sort direction", example = "ASC") @RequestParam(required = false)
          @Nullable SortDirection dir,
      @Parameter(description = "Maximum items per page (1-200)", example = "50")
          @RequestParam(required = false)
          @Nullable Integer limit,
      @Parameter(description = "Cursor for pagination (from previous response)")
          @RequestParam(required = false)
          @Nullable String cursor,
      @Parameter(description = "Search by name substring", example = "translation")
          @RequestParam(required = false)
          @Nullable String search,
      @Parameter(description = "Include total count in response") @RequestParam(required = false)
          @Nullable Boolean includeTotal) {

    ListProjectsQuery query = new ListProjectsQuery(sort, dir, limit, cursor, search, includeTotal);
    return listProjects.execute(query);
  }

  /** Type alias for OpenAPI documentation. */
  private record ProjectSeekPage(java.util.List<ProjectSummary> items, SeekPage.PageInfo page) {}
}
