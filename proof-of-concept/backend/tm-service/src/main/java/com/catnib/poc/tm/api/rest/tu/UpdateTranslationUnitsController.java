package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.dto.tu.UpdateTranslationUnitsCommand;
import com.catnib.poc.tm.usecase.tu.UpdateTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for bulk update of translation units.
 *
 * <p>Supports partial updates: null fields are ignored.
 */
@RestController
@RequestMapping("/api/v1/translation-memories/{tmId}/translation-units")
@Tag(name = "Translation Units")
public class UpdateTranslationUnitsController {

  private final UpdateTranslationUnits updateTranslationUnits;

  public UpdateTranslationUnitsController(UpdateTranslationUnits updateTranslationUnits) {
    this.updateTranslationUnits = updateTranslationUnits;
  }

  @PatchMapping
  @Operation(
      summary = "Update translation units",
      description =
          "Updates multiple translation units in a single transaction. Null fields are ignored.")
  @ApiResponse(responseCode = "200", description = "Translation units updated successfully")
  @ApiResponse(responseCode = "400", description = "Invalid input or language code mismatch")
  @ApiResponse(responseCode = "404", description = "Translation memory or unit not found")
  public List<TranslationUnitSummary> updateTranslationUnits(
      @Parameter(description = "Translation memory ID") @PathVariable UUID tmId,
      @Valid @RequestBody UpdateTranslationUnitsCommand command) {
    return updateTranslationUnits.execute(tmId, command);
  }
}
