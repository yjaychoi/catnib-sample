package com.catnib.poc.tm.api.rest.tm;

import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery.TranslationMemorySortField;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.tm.ListTranslationMemories;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Controller for listing translation memories with offset pagination. */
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
          "Lists all translation memories with offset pagination. Supports sorting and filtering by name.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved translation memories")
  @GetMapping
  PageOf<TranslationMemorySummary> list(
      @Parameter(description = "Starting index (0-based)", example = "0")
          @RequestParam(defaultValue = "0")
          int offset,
      @Parameter(description = "Maximum items per page (1-200)", example = "50")
          @RequestParam(defaultValue = "50")
          int limit,
      @Parameter(description = "Field to sort by", example = "NAME") @RequestParam(required = false)
          @Nullable TranslationMemorySortField sort,
      @Parameter(description = "Sort direction", example = "ASC") @RequestParam(required = false)
          @Nullable SortDirection dir,
      @Parameter(description = "Search by name pattern", example = "product")
          @RequestParam(required = false)
          @Nullable String search) {

    ListTranslationMemoriesQuery query =
        new ListTranslationMemoriesQuery(offset, limit, sort, dir, search);
    return listTranslationMemories.execute(query);
  }
}
