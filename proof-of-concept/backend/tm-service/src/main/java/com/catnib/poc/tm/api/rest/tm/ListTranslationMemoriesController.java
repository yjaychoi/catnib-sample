package com.catnib.poc.tm.api.rest.tm;

import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.platform.security.RequireReadScope;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.tm.ListTranslationMemories;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;

/** Controller for listing translation memories with offset pagination. */
@TranslationMemoryRestController
public class ListTranslationMemoriesController {

  private final ListTranslationMemories listTranslationMemories;

  ListTranslationMemoriesController(ListTranslationMemories listTranslationMemories) {
    this.listTranslationMemories = listTranslationMemories;
  }

  @Operation(
      operationId = "getTranslationMemories",
      summary = "List translation memories",
      description =
          "Lists all translation memories with offset pagination. Supports sorting and filtering by name.")
  @ApiResponse(responseCode = "200", description = "Successfully retrieved translation memories")
  @GetMapping
  @RequireReadScope
  PageOf<TranslationMemorySummary> list(
      @ParameterObject @Valid ListTranslationMemoriesQuery query) {
    return listTranslationMemories.execute(query);
  }
}
