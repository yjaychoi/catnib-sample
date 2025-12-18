package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery.TranslationUnitSortField;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.usecase.tu.ListTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/** Controller for listing translation units with offset pagination. */
@TranslationUnitRestController
public class ListTranslationUnitsController {

  private final ListTranslationUnits listTranslationUnits;

  ListTranslationUnitsController(ListTranslationUnits listTranslationUnits) {
    this.listTranslationUnits = listTranslationUnits;
  }

  @Operation(
      operationId = "getApiV1TranslationUnits",
      summary = "List translation units",
      description =
          "Lists translation units in a translation memory with offset pagination. "
              + "Supports sorting and search.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved translation units")
  @GetMapping
  PageOf<TranslationUnitSummary> list(
      @PathVariable UUID tmId,
      @Parameter(description = "Starting index (0-based)", example = "0")
          @RequestParam(defaultValue = "0")
          int offset,
      @Parameter(description = "Maximum items per page (1-200)", example = "50")
          @RequestParam(defaultValue = "50")
          int limit,
      @Parameter(description = "Field to sort by") @RequestParam(required = false)
          @Nullable TranslationUnitSortField sort,
      @Parameter(description = "Sort direction") @RequestParam(required = false)
          @Nullable SortDirection dir,
      @Parameter(description = "Search pattern") @RequestParam(required = false)
          @Nullable String search,
      @Parameter(description = "Fields to search (SOURCE_SEG or target lang codes)")
          @RequestParam(required = false)
          @Nullable List<String> searchTargets) {

    ListTranslationUnitsQuery query =
        new ListTranslationUnitsQuery(offset, limit, sort, dir, search, searchTargets);
    return listTranslationUnits.execute(tmId, query);
  }
}
