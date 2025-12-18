package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.tm.dto.tu.DeleteTranslationUnitsCommand;
import com.catnib.poc.tm.usecase.tu.DeleteTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for bulk deletion of translation units.
 *
 * <p>Missing IDs are silently ignored.
 */
@RestController
@RequestMapping("/api/v1/translation-memories/{tmId}/translation-units")
@Tag(name = "Translation Units")
public class DeleteTranslationUnitsController {

  private final DeleteTranslationUnits deleteTranslationUnits;

  public DeleteTranslationUnitsController(DeleteTranslationUnits deleteTranslationUnits) {
    this.deleteTranslationUnits = deleteTranslationUnits;
  }

  @DeleteMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Delete translation units",
      description = "Deletes multiple translation units in a single transaction")
  @ApiResponse(responseCode = "204", description = "Translation units deleted successfully")
  @ApiResponse(responseCode = "404", description = "Translation memory not found")
  public void deleteTranslationUnits(
      @Parameter(description = "Translation memory ID") @PathVariable UUID tmId,
      @Valid @RequestBody DeleteTranslationUnitsCommand command) {
    deleteTranslationUnits.execute(tmId, command);
  }
}
