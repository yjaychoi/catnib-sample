package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.common.validation.Bcp47LanguageCode;
import com.catnib.poc.common.validation.MaxCollectionSize;
import com.catnib.poc.tm.validation.UniqueCanonicalVariantTargetLanguages;
import com.catnib.poc.tm.validation.VariantTargetLanguageCarrier;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;

/**
 * Command for creating multiple translation units in a single transaction.
 *
 * <p>This is the primary API for creating TUs. Single-TU creation endpoints delegate to this.
 */
@Schema(description = "Command to create multiple translation units")
public record CreateTranslationUnitsCommand(
    @Schema(description = "List of translation units to create")
        @NotEmpty(message = "At least one translation unit is required")
        @MaxCollectionSize(200)
        List<@Valid TranslationUnitInput> units) {

  /**
   * Input for a single translation unit.
   *
   * @param sourceLang Source language code (must match TM's source language)
   * @param sourceSeg Source segment text
   * @param variants Target language variants (must use languages configured in TM)
   */
  @Schema(description = "A translation unit to create")
  public record TranslationUnitInput(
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

  /**
   * Input for a translation unit variant.
   *
   * @param targetLang Target language code (must be in TM's target languages)
   * @param targetSeg Target segment text
   */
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
