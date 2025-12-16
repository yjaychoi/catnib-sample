package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery.TranslationUnitSortField;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.usecase.tu.ListTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/** Controller for listing translation units with keyset pagination. */
@TranslationUnitRestController
public class ListTranslationUnitsController {

  private final ListTranslationUnits listTranslationUnits;

  ListTranslationUnitsController(ListTranslationUnits listTranslationUnits) {
    this.listTranslationUnits = listTranslationUnits;
  }

  @Operation(
      operationId = "getApiV1TranslationUnits",
      summary = "List translation units",
      description = "Lists all translation units in a translation memory with keyset pagination.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Successfully retrieved translation units",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = TranslationUnitSeekPage.class)))
  })
  @GetMapping
  SeekPage<TranslationUnitSummary> list(
      @PathVariable UUID tmId,
      @Parameter(description = "Field to sort by") @RequestParam(required = false)
          @Nullable TranslationUnitSortField sort,
      @Parameter(description = "Sort direction") @RequestParam(required = false)
          @Nullable SortDirection dir,
      @Parameter(description = "Maximum items per page (1-200)") @RequestParam(required = false)
          @Nullable Integer limit,
      @Parameter(description = "Cursor for pagination") @RequestParam(required = false)
          @Nullable String cursor,
      @Parameter(description = "Search terms") @RequestParam(required = false)
          @Nullable List<String> search,
      @Parameter(description = "Fields to search (SOURCE_SEG or target lang codes)")
          @RequestParam(required = false)
          @Nullable List<String> searchTargets,
      @Parameter(description = "Include total count in response") @RequestParam(required = false)
          @Nullable Boolean includeTotal) {

    ListTranslationUnitsQuery query =
        new ListTranslationUnitsQuery(
            sort, dir, limit, cursor, search, searchTargets, includeTotal);
    return listTranslationUnits.execute(tmId, query);
  }

  /** Type alias for OpenAPI documentation. */
  private record TranslationUnitSeekPage(
      List<TranslationUnitSummary> items, SeekPage.PageInfo page) {}
}
