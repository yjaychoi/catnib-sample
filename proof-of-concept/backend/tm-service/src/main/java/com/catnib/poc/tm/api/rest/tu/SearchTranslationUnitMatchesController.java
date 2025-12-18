package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.common.pagination.SearchMatches;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery.TranslationUnitSortField;
import com.catnib.poc.tm.usecase.tu.SearchTranslationUnitMatches;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/** Controller for finding search match indices in translation units. */
@TranslationUnitRestController
public class SearchTranslationUnitMatchesController {

  private final SearchTranslationUnitMatches searchMatches;

  SearchTranslationUnitMatchesController(SearchTranslationUnitMatches searchMatches) {
    this.searchMatches = searchMatches;
  }

  @Operation(
      operationId = "getApiV1TranslationUnitMatches",
      summary = "Get search match indices",
      description =
          "Returns indices of all translation units matching the search pattern. "
              + "Used for 'jump to next match' functionality in the client.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved match indices")
  @GetMapping("/matches")
  SearchMatches matches(
      @PathVariable UUID tmId,
      @Parameter(description = "Search pattern", required = true) @RequestParam String search,
      @Parameter(description = "Field to sort by") @RequestParam(required = false)
          @Nullable TranslationUnitSortField sort,
      @Parameter(description = "Sort direction") @RequestParam(required = false)
          @Nullable SortDirection dir,
      @Parameter(description = "Fields to search (SOURCE_SEG or target lang codes)")
          @RequestParam(required = false)
          @Nullable List<String> searchTargets) {

    ListTranslationUnitsQuery query =
        new ListTranslationUnitsQuery(0, 1, sort, dir, search, searchTargets);
    return searchMatches.execute(tmId, query);
  }
}
