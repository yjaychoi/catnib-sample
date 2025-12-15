package com.catnib.poc.editor.api.rest.project;

import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.project.SearchProjects;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@ProjectRestController
public class SearchProjectsController {

  private final SearchProjects searchProjects;

  SearchProjectsController(SearchProjects searchProjects) {
    this.searchProjects = searchProjects;
  }

  @Operation(
      operationId = "searchApiV1Projects",
      summary = "Search projects by name",
      description =
          "Searches for projects using fuzzy name matching. Uses pg_trgm in PostgreSQL "
              + "(SaaS mode) or LIKE search in SQLite (Desktop mode).")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Successfully retrieved matching projects",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                array = @ArraySchema(schema = @Schema(implementation = ProjectSummary.class))))
  })
  @GetMapping("/search")
  List<ProjectSummary> search(
      @Parameter(description = "Search query for fuzzy name matching", example = "translation")
          @RequestParam
          @Size(min = 2, max = 100)
          String q) {
    return searchProjects.execute(q);
  }
}
