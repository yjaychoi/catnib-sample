package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.platform.validation.Bcp47LanguageCode;
import com.catnib.poc.platform.validation.MaxCollectionSize;
import com.catnib.poc.tm.validation.UniqueCanonicalVariantTargetLanguages;
import com.catnib.poc.tm.validation.VariantTargetLanguageCarrier;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;

@Schema(description = "Command to create multiple translation units")
public record CreateTranslationUnitsCommand(
    @Schema(description = "List of translation units to create")
        @NotEmpty(message = "At least one translation unit is required")
        @MaxCollectionSize(200)
        List<@Valid TranslationUnitInput> units) {

  @Schema(description = "A translation unit to create")
  public record TranslationUnitInput(
      @Schema(
              description =
                  "Stable user-facing entry identifier. Document-confirm flows must pass the "
                      + "imported string identity rather than a storage UUID.",
              example = "tm_legal_contact_support")
          @NotBlank(message = "String ID is required")
          @Size(max = 191)
          String stringId,
      @Schema(description = "Source language code (BCP 47 format)", example = "en-US")
          @NotBlank(message = "Source language is required")
          @Size(max = 12)
          @Bcp47LanguageCode
          String sourceLang,
      @Schema(description = "Source segment text", example = "Hello, world!")
          @NotBlank(message = "Source segment is required")
          String sourceSeg,
      @Schema(description = "Target language variants")
          @NotEmpty(message = "At least one variant is required")
          @UniqueCanonicalVariantTargetLanguages
          Set<@Valid VariantInput> variants) {}

  @Schema(description = "A translation variant")
  public record VariantInput(
      @Schema(description = "Target language code (BCP 47 format)", example = "ko-KR")
          @NotBlank(message = "Target language is required")
          @Size(max = 12)
          @Bcp47LanguageCode
          String targetLang,
      @Schema(description = "Target segment text", example = "안녕하세요!")
          @NotBlank(message = "Target segment is required")
          String targetSeg)
      implements VariantTargetLanguageCarrier {}
}
