package com.catnib.poc.tm.api.rest.tm;

import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.tm.SearchTranslationMemories;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@TranslationMemoryRestController
public class SearchTranslationMemoriesController {

  private final SearchTranslationMemories searchTranslationMemories;

  SearchTranslationMemoriesController(SearchTranslationMemories searchTranslationMemories) {
    this.searchTranslationMemories = searchTranslationMemories;
  }

  @Operation(
      operationId = "searchApiV1TranslationMemories",
      summary = "Search translation memories by name",
      description =
          "Searches for translation memories using fuzzy name matching. Uses pg_trgm in "
              + "PostgreSQL (SaaS mode) or LIKE search in SQLite (Desktop mode).")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Successfully retrieved matching translation memories",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                array =
                    @ArraySchema(
                        schema = @Schema(implementation = TranslationMemorySummary.class))))
  })
  @GetMapping("/search")
  List<TranslationMemorySummary> search(
      @Parameter(description = "Search query for fuzzy name matching", example = "english")
          @RequestParam
          @Size(min = 2, max = 100)
          String q) {
    return searchTranslationMemories.execute(q);
  }
}
