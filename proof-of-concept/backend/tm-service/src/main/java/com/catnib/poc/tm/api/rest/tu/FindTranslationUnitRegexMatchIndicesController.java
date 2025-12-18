package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.common.pagination.MatchedIndices;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.usecase.tu.FindTranslationUnitRegexMatchIndices;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Controller for finding regex match indices in translation units.
 *
 * <p>Returns row indices where the regex pattern matches, used for "jump to next match"
 * functionality in virtualized tables.
 */
@TranslationUnitRestController
public class FindTranslationUnitRegexMatchIndicesController {

  private final FindTranslationUnitRegexMatchIndices findRegexMatchIndices;

  FindTranslationUnitRegexMatchIndicesController(
      FindTranslationUnitRegexMatchIndices findRegexMatchIndices) {
    this.findRegexMatchIndices = findRegexMatchIndices;
  }

  @Operation(
      operationId = "getApiV1TranslationUnitRegexMatches",
      summary = "Get regex match indices",
      description =
          "Returns indices of all translation units matching the regex pattern. "
              + "Used for 'jump to next match' functionality in the client.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved match indices")
  @GetMapping("/regex-matches")
  MatchedIndices regexMatches(
      @PathVariable UUID tmId,
      @org.springdoc.core.annotations.ParameterObject @jakarta.validation.Valid
          ListTranslationUnitsQuery query) {
    return findRegexMatchIndices.execute(tmId, query);
  }
}
