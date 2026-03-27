package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.platform.security.RequireWriteScope;
import com.catnib.poc.platform.web.ErrorResponse;
import com.catnib.poc.tm.dto.tu.DeleteTranslationUnitsCommand;
import com.catnib.poc.tm.usecase.tu.DeleteTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;

@TranslationUnitRestController
public class DeleteTranslationUnitsController {

  private final DeleteTranslationUnits deleteTranslationUnits;

  DeleteTranslationUnitsController(DeleteTranslationUnits deleteTranslationUnits) {
    this.deleteTranslationUnits = deleteTranslationUnits;
  }

  @Operation(
      operationId = "deleteTranslationUnits",
      summary = "Delete translation units",
      description =
          "Deletes multiple translation units in a single transaction. All requested IDs must exist under the path translation memory.")
  @ApiResponses({
    @ApiResponse(responseCode = "204", description = "Translation units deleted successfully"),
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
  @DeleteMapping
  @RequireWriteScope
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(
      @Parameter(
              description = "Translation memory ID",
              example = "660e8400-e29b-41d4-a716-446655440001")
          @PathVariable
          UUID tmId,
      @Valid @RequestBody DeleteTranslationUnitsCommand command) {
    deleteTranslationUnits.execute(tmId, command);
  }
}
