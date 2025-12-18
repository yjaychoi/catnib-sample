package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.tm.dto.tu.DeleteTranslationUnitsCommand;
import com.catnib.poc.tm.usecase.tu.DeleteTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for deleting a single translation unit.
 *
 * <p>Delegates to the bulk deletion use case internally.
 */
@RestController
@RequestMapping("/api/v1/translation-memories/{tmId}/translation-units")
@Tag(name = "Translation Units")
public class DeleteTranslationUnitController {

  private final DeleteTranslationUnits deleteTranslationUnits;

  public DeleteTranslationUnitController(DeleteTranslationUnits deleteTranslationUnits) {
    this.deleteTranslationUnits = deleteTranslationUnits;
  }

  @DeleteMapping("/{tuId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Delete a single translation unit",
      description = "Deletes one translation unit. Internally delegates to the bulk API.")
  @ApiResponse(responseCode = "204", description = "Translation unit deleted successfully")
  @ApiResponse(responseCode = "404", description = "Translation memory not found")
  public void deleteTranslationUnit(
      @Parameter(description = "Translation memory ID") @PathVariable UUID tmId,
      @Parameter(description = "Translation unit ID") @PathVariable UUID tuId) {
    DeleteTranslationUnitsCommand bulkCommand = new DeleteTranslationUnitsCommand(Set.of(tuId));
    deleteTranslationUnits.execute(tmId, bulkCommand);
  }
}
