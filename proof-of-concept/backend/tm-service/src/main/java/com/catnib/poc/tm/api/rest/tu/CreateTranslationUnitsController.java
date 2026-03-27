package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.platform.security.RequireWriteScope;
import com.catnib.poc.platform.web.ErrorResponse;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.usecase.tu.CreateTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * REST controller for bulk creation of translation units.
 *
 * <p>This is the primary API for creating TUs. Single-entity creation delegates to this.
 */
@TranslationUnitRestController
public class CreateTranslationUnitsController {

  private final CreateTranslationUnits createTranslationUnits;

  CreateTranslationUnitsController(CreateTranslationUnits createTranslationUnits) {
    this.createTranslationUnits = createTranslationUnits;
  }

  @Operation(
      operationId = "createTranslationUnits",
      summary = "Create translation units",
      description = "Creates multiple translation units in a single transaction.")
  @ApiResponses({
    @ApiResponse(responseCode = "201", description = "Translation units created successfully"),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid input or language code mismatch",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "403",
        description = "Caller is not authorized to modify this translation memory",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "404",
        description = "Translation memory not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping
  @RequireWriteScope
  @ResponseStatus(HttpStatus.CREATED)
  List<TranslationUnitSummary> create(
      @Parameter(
              description = "Translation memory ID",
              example = "660e8400-e29b-41d4-a716-446655440001")
          @PathVariable
          UUID tmId,
      @Valid @RequestBody CreateTranslationUnitsCommand command) {
    return createTranslationUnits.execute(tmId, command);
  }
}
