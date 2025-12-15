package com.catnib.poc.tm.api.rest.tm;

import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.tm.ListTranslationMemories;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@TranslationMemoryRestController
public class ListTranslationMemoriesController {

  private final ListTranslationMemories listTranslationMemories;

  ListTranslationMemoriesController(ListTranslationMemories listTranslationMemories) {
    this.listTranslationMemories = listTranslationMemories;
  }

  @Operation(
      operationId = "getApiV1TranslationMemories",
      summary = "List all translation memories",
      description =
          "Retrieves all translation memories. Optionally filter by exact name match "
              + "using the 'name' query parameter.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Successfully retrieved translation memories",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                array =
                    @ArraySchema(
                        schema = @Schema(implementation = TranslationMemorySummary.class))))
  })
  @GetMapping
  List<TranslationMemorySummary> list(
      @Parameter(
              description = "Filter translation memories by exact name match",
              example = "Product Manual TM")
          @RequestParam(name = "name", required = false)
          String name) {
    return listTranslationMemories.execute(name);
  }
}
