package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.platform.validation.MaxCollectionSize;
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

@Schema(description = "Command to update multiple translation units")
public record UpdateTranslationUnitsCommand(
    @Schema(description = "List of translation unit updates")
        @NotEmpty(message = "At least one update is required")
        @MaxCollectionSize(200)
        List<@Valid TranslationUnitUpdate> units) {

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
