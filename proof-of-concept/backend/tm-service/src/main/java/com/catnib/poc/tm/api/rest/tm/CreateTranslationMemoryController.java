package com.catnib.poc.tm.api.rest.tm;

import com.catnib.poc.common.web.ErrorResponse;
import com.catnib.poc.tm.dto.tm.CreateTranslationMemoryCommand;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.tm.CreateTranslationMemory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;

@TranslationMemoryRestController
public class CreateTranslationMemoryController {

  private final CreateTranslationMemory createTranslationMemory;

  CreateTranslationMemoryController(CreateTranslationMemory createTranslationMemory) {
    this.createTranslationMemory = createTranslationMemory;
  }

  @Operation(
      operationId = "createApiV1TranslationMemory",
      summary = "Create a new translation memory",
      description = "Creates a new translation memory with the specified name and language pair.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "201",
        description = "Translation memory created successfully",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = TranslationMemorySummary.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid request - validation failed",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  TranslationMemorySummary create(@RequestBody @Valid CreateTranslationMemoryCommand command) {
    return createTranslationMemory.execute(command);
  }
}
