package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.common.validation.MaxCollectionSize;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.VariantInput;
import com.catnib.poc.tm.validation.UniqueCanonicalVariantTargetLanguages;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Command for updating multiple translation units in a single transaction.
 *
 * <p>Fields set to null are not updated. Only non-null fields are applied.
 */
@Schema(description = "Command to update multiple translation units")
public record UpdateTranslationUnitsCommand(
    @Schema(description = "List of translation unit updates")
        @NotEmpty(message = "At least one update is required")
        @MaxCollectionSize(200)
        List<@Valid TranslationUnitUpdate> units) {

  /**
   * Update for a single translation unit.
   *
   * <p>Null fields are ignored (no change). Non-null fields overwrite existing values.
   *
   * @param id ID of the translation unit to update
   * @param sourceSeg New source segment text (null = no change)
   * @param variants New set of variants (null = no change; replaces all existing variants)
   */
  @Schema(description = "Update for a single translation unit")
  public record TranslationUnitUpdate(
      @Schema(description = "Translation unit ID") @NotNull(message = "ID is required") UUID id,
      @Schema(description = "New source segment text (null = no change)")
          @Nullable String sourceSeg,
      @Schema(description = "New variants (null = no change; replaces all existing)")
          @Nullable
          @UniqueCanonicalVariantTargetLanguages
          Set<@Valid VariantInput> variants) {}
}
