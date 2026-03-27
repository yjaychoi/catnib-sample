package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.security.RequireReadScope;
import com.catnib.poc.platform.web.ErrorResponse;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.usecase.tu.ListTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.MediaType;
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
      operationId = "getTranslationUnits",
      summary = "List translation units",
      description =
          "Lists translation units in a translation memory with offset pagination. "
              + "Supports sorting and search.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved translation units")
  @ApiResponse(
      responseCode = "403",
      description = "Caller is not authorized to read this translation memory",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = ErrorResponse.class)))
  @ApiResponse(responseCode = "404", description = "Translation memory not found")
  @GetMapping
  @RequireReadScope
  PageOf<TranslationUnitSummary> list(
      @PathVariable UUID tmId, @ParameterObject @Valid ListTranslationUnitsQuery query) {
    return listTranslationUnits.execute(tmId, query);
  }
}
