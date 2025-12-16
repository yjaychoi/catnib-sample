package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.common.pagination.SortDirection;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery.TranslationUnitSortField;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.usecase.tu.LocateTranslationUnit;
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

/** Controller for locating a translation unit and returning a window around it. */
@TranslationUnitRestController
public class LocateTranslationUnitController {

  private final LocateTranslationUnit locateTranslationUnit;

  LocateTranslationUnitController(LocateTranslationUnit locateTranslationUnit) {
    this.locateTranslationUnit = locateTranslationUnit;
  }

  @Operation(
      operationId = "locateApiV1TranslationUnit",
      summary = "Locate translation unit",
      description =
          "Locates a translation unit by ID and returns a window of items around it. "
              + "Use this after sort changes to maintain focus on the same item.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Successfully located translation unit",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = TranslationUnitSeekPage.class)))
  })
  @GetMapping("/locate")
  SeekPage<TranslationUnitSummary> locate(
      @PathVariable UUID tmId,
      @Parameter(description = "ID of the translation unit to locate", required = true)
          @RequestParam
          UUID id,
      @Parameter(description = "Field to sort by") @RequestParam(required = false)
          @Nullable TranslationUnitSortField sort,
      @Parameter(description = "Sort direction") @RequestParam(required = false)
          @Nullable SortDirection dir,
      @Parameter(description = "Window size around the located item")
          @RequestParam(required = false)
          @Nullable Integer limit,
      @Parameter(description = "Search terms") @RequestParam(required = false)
          @Nullable List<String> search,
      @Parameter(description = "Fields to search") @RequestParam(required = false)
          @Nullable List<String> searchTargets,
      @Parameter(description = "Include total count in response") @RequestParam(required = false)
          @Nullable Boolean includeTotal) {

    ListTranslationUnitsQuery query =
        new ListTranslationUnitsQuery(sort, dir, limit, null, search, searchTargets, includeTotal);
    return locateTranslationUnit.execute(tmId, id, query);
  }

  /** Type alias for OpenAPI documentation. */
  private record TranslationUnitSeekPage(
      List<TranslationUnitSummary> items, SeekPage.PageInfo page) {}
}
