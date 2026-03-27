package com.catnib.poc.tm.api.rest.tu;

import com.catnib.poc.platform.security.RequireWriteScope;
import com.catnib.poc.platform.web.ErrorResponse;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.VariantInput;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.dto.tu.UpdateTranslationUnitsCommand;
import com.catnib.poc.tm.dto.tu.UpdateTranslationUnitsCommand.TranslationUnitUpdate;
import com.catnib.poc.tm.usecase.tu.UpdateTranslationUnits;
import com.catnib.poc.tm.validation.UniqueCanonicalVariantTargetLanguages;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;

@TranslationUnitRestController
public class UpdateTranslationUnitController {

  private final UpdateTranslationUnits updateTranslationUnits;

  UpdateTranslationUnitController(UpdateTranslationUnits updateTranslationUnits) {
    this.updateTranslationUnits = updateTranslationUnits;
  }

  @Operation(
      operationId = "updateTranslationUnit",
      summary = "Update a single translation unit",
      description =
          "Updates one translation unit. Null fields are ignored. Delegates to bulk API with strict path-scope checks.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Translation unit updated successfully"),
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
  @PatchMapping("/{tuId}")
  @RequireWriteScope
  TranslationUnitSummary update(
      @Parameter(
              description = "Translation memory ID",
              example = "660e8400-e29b-41d4-a716-446655440001")
          @PathVariable
          UUID tmId,
      @Parameter(
              description = "Translation unit ID",
              example = "770e8400-e29b-41d4-a716-446655440002")
          @PathVariable
          UUID tuId,
      @Valid @RequestBody SingleUpdateInput input) {
    TranslationUnitUpdate update = new TranslationUnitUpdate(tuId, input.sourceSeg, input.variants);
    UpdateTranslationUnitsCommand bulkCommand = new UpdateTranslationUnitsCommand(List.of(update));
    List<TranslationUnitSummary> results = updateTranslationUnits.execute(tmId, bulkCommand);
    return results.getFirst();
  }

  @Schema(description = "Update input for a single translation unit")
  public record SingleUpdateInput(
      @Schema(description = "New source segment text (null = no change)")
          @Nullable String sourceSeg,
      @Schema(description = "New variants (null = no change)")
          @Nullable
          @UniqueCanonicalVariantTargetLanguages
          Set<@Valid VariantInput> variants) {}
}
