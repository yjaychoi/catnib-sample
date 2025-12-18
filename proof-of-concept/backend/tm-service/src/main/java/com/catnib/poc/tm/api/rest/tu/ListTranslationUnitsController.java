package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.usecase.tu.ListTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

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
      @org.springdoc.core.annotations.ParameterObject @jakarta.validation.Valid
          ListTranslationUnitsQuery query) {
    return listTranslationUnits.execute(tmId, query);
  }
}
