package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.platform.pagination.MatchedIndices;
import com.catnib.poc.platform.security.RequireReadScope;
import com.catnib.poc.platform.web.ErrorResponse;
import com.catnib.poc.tm.dto.tu.SearchMatchIndicesQuery;
import com.catnib.poc.tm.usecase.tu.SearchMatchingTranslationUnitIndices;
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

/**
 * Controller for finding matching indices in translation units.
 *
 * <p>Returns row indices where the search pattern matches, used for "jump to next match"
 * functionality in virtualized tables.
 */
@TranslationUnitRestController
public class SearchMatchingTranslationUnitIndicesController {

  private final SearchMatchingTranslationUnitIndices searchIndices;

  SearchMatchingTranslationUnitIndicesController(
      SearchMatchingTranslationUnitIndices searchIndices) {
    this.searchIndices = searchIndices;
  }

  @Operation(
      operationId = "getTranslationUnitMatches",
      summary = "Get matching indices",
      description =
          "Returns indices of all translation units matching the search criteria. "
              + "Used for 'jump to next match' functionality in the client.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved match indices")
  @ApiResponse(
      responseCode = "403",
      description = "Caller is not authorized to read this translation memory",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = ErrorResponse.class)))
  @ApiResponse(responseCode = "404", description = "Translation memory not found")
  @GetMapping("/search-matches")
  @RequireReadScope
  MatchedIndices matches(
      @PathVariable UUID tmId, @ParameterObject @Valid SearchMatchIndicesQuery query) {
    return searchIndices.execute(tmId, query);
  }
}
