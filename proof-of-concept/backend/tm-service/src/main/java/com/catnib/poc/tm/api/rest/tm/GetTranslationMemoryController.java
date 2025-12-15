package com.catnib.poc.tm.api.rest.tm;

import com.catnib.poc.common.web.ErrorResponse;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.tm.GetTranslationMemory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@TranslationMemoryRestController
public class GetTranslationMemoryController {

  private final GetTranslationMemory getTranslationMemory;

  GetTranslationMemoryController(GetTranslationMemory getTranslationMemory) {
    this.getTranslationMemory = getTranslationMemory;
  }

  @Operation(
      operationId = "getApiV1TranslationMemory",
      summary = "Get a translation memory by ID",
      description = "Retrieves a single translation memory by its unique identifier.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Successfully retrieved translation memory",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = TranslationMemorySummary.class))),
    @ApiResponse(
        responseCode = "404",
        description = "Translation memory not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @GetMapping("/{id}")
  TranslationMemorySummary get(
      @Parameter(
              description = "Translation memory ID",
              example = "660e8400-e29b-41d4-a716-446655440001")
          @PathVariable
          UUID id) {
    return getTranslationMemory.execute(id);
  }
}
