package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.VariantInput;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.dto.tu.UpdateTranslationUnitsCommand;
import com.catnib.poc.tm.dto.tu.UpdateTranslationUnitsCommand.TranslationUnitUpdate;
import com.catnib.poc.tm.usecase.tu.UpdateTranslationUnits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for updating a single translation unit.
 *
 * <p>Delegates to the bulk update use case internally.
 */
@RestController
@RequestMapping("/api/v1/translation-memories/{tmId}/translation-units")
@Tag(name = "Translation Units")
public class UpdateTranslationUnitController {

  private final UpdateTranslationUnits updateTranslationUnits;

  public UpdateTranslationUnitController(UpdateTranslationUnits updateTranslationUnits) {
    this.updateTranslationUnits = updateTranslationUnits;
  }

  @PatchMapping("/{tuId}")
  @Operation(
      summary = "Update a single translation unit",
      description = "Updates one translation unit. Null fields are ignored. Delegates to bulk API.")
  @ApiResponse(responseCode = "200", description = "Translation unit updated successfully")
  @ApiResponse(responseCode = "400", description = "Invalid input or language code mismatch")
  @ApiResponse(responseCode = "404", description = "Translation memory or unit not found")
  public TranslationUnitSummary updateTranslationUnit(
      @Parameter(description = "Translation memory ID") @PathVariable UUID tmId,
      @Parameter(description = "Translation unit ID") @PathVariable UUID tuId,
      @Valid @RequestBody SingleUpdateInput input) {
    TranslationUnitUpdate update = new TranslationUnitUpdate(tuId, input.sourceSeg, input.variants);
    UpdateTranslationUnitsCommand bulkCommand = new UpdateTranslationUnitsCommand(List.of(update));
    List<TranslationUnitSummary> results = updateTranslationUnits.execute(tmId, bulkCommand);
    return results.getFirst();
  }

  /** Input for single TU update (without ID, which comes from path). */
  @Schema(description = "Update input for a single translation unit")
  public record SingleUpdateInput(
      @Schema(description = "New source segment text (null = no change)")
          @Nullable String sourceSeg,
      @Schema(description = "New variants (null = no change)")
          @Nullable Set<@Valid VariantInput> variants) {}
}
