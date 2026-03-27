package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.platform.security.RequireWriteScope;
import com.catnib.poc.platform.web.ErrorResponse;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.dto.tu.UpdateTranslationUnitsCommand;
import com.catnib.poc.tm.usecase.tu.UpdateTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;

@TranslationUnitRestController
public class UpdateTranslationUnitsController {

  private final UpdateTranslationUnits updateTranslationUnits;

  UpdateTranslationUnitsController(UpdateTranslationUnits updateTranslationUnits) {
    this.updateTranslationUnits = updateTranslationUnits;
  }

  @Operation(
      operationId = "updateTranslationUnits",
      summary = "Update translation units",
      description =
          "Updates multiple translation units in a single transaction. Null fields are ignored. All requested IDs must belong to the path translation memory.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Translation units updated successfully"),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid input or language code mismatch",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "404",
        description =
            "Translation memory not found, or at least one translation unit ID does not exist under the path translation memory",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "403",
        description = "Forbidden",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PatchMapping
  @RequireWriteScope
  List<TranslationUnitSummary> update(
      @Parameter(
              description = "Translation memory ID",
              example = "660e8400-e29b-41d4-a716-446655440001")
          @PathVariable
          UUID tmId,
      @Valid @RequestBody UpdateTranslationUnitsCommand command) {
    return updateTranslationUnits.execute(tmId, command);
  }
}
