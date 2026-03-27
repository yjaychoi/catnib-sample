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
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseStatus;

@TranslationUnitRestController
public class DeleteTranslationUnitController {

  private final DeleteTranslationUnits deleteTranslationUnits;

  DeleteTranslationUnitController(DeleteTranslationUnits deleteTranslationUnits) {
    this.deleteTranslationUnits = deleteTranslationUnits;
  }

  @Operation(
      operationId = "deleteTranslationUnit",
      summary = "Delete a single translation unit",
      description =
          "Deletes one translation unit. Internally delegates to the bulk API with strict path-scope checks.")
  @ApiResponses({
    @ApiResponse(responseCode = "204", description = "Translation unit deleted successfully"),
    @ApiResponse(
        responseCode = "404",
        description =
            "Translation memory not found, or the translation unit does not exist under the path translation memory",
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
  @DeleteMapping("/{tuId}")
  @RequireWriteScope
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(
      @Parameter(
              description = "Translation memory ID",
              example = "660e8400-e29b-41d4-a716-446655440001")
          @PathVariable
          UUID tmId,
      @Parameter(
              description = "Translation unit ID",
              example = "770e8400-e29b-41d4-a716-446655440002")
          @PathVariable
          UUID tuId) {
    DeleteTranslationUnitsCommand bulkCommand = new DeleteTranslationUnitsCommand(Set.of(tuId));
    deleteTranslationUnits.execute(tmId, bulkCommand);
  }
}
