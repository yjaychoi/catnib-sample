package com.catnib.poc.tm.api.rest.tm;

import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery.TranslationMemorySortField;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.tm.ListTranslationMemories;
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

/** Controller for listing translation memories with keyset pagination. */
@TranslationMemoryRestController
public class ListTranslationMemoriesController {

  private final ListTranslationMemories listTranslationMemories;

  ListTranslationMemoriesController(ListTranslationMemories listTranslationMemories) {
    this.listTranslationMemories = listTranslationMemories;
  }

  @Operation(
      operationId = "getApiV1TranslationMemories",
      summary = "List translation memories",
      description =
          "Lists all translation memories with keyset pagination. Supports sorting, "
              + "filtering by name, and cursor-based navigation for efficient scrolling.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Successfully retrieved translation memories",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = TranslationMemorySeekPage.class)))
  })
  @GetMapping
  SeekPage<TranslationMemorySummary> list(
      @Parameter(description = "Field to sort by", example = "NAME") @RequestParam(required = false)
          @Nullable TranslationMemorySortField sort,
      @Parameter(description = "Sort direction", example = "ASC") @RequestParam(required = false)
          @Nullable SortDirection dir,
      @Parameter(description = "Maximum items per page (1-200)", example = "50")
          @RequestParam(required = false)
          @Nullable Integer limit,
      @Parameter(description = "Cursor for pagination (from previous response)")
          @RequestParam(required = false)
          @Nullable String cursor,
      @Parameter(description = "Search by name substring", example = "product")
          @RequestParam(required = false)
          @Nullable String search,
      @Parameter(description = "Include total count in response") @RequestParam(required = false)
          @Nullable Boolean includeTotal) {

    ListTranslationMemoriesQuery query =
        new ListTranslationMemoriesQuery(sort, dir, limit, cursor, search, includeTotal);
    return listTranslationMemories.execute(query);
  }

  /** Type alias for OpenAPI documentation. */
  private record TranslationMemorySeekPage(
      java.util.List<TranslationMemorySummary> items, SeekPage.PageInfo page) {}
}
