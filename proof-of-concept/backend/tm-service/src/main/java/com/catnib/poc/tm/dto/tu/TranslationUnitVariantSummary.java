package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Translation unit target-language variant")
public record TranslationUnitVariantSummary(
    @Schema(description = "Target language code (BCP 47 format)", example = "ko-KR")
        String targetLang,
    @Schema(description = "Target segment text", example = "안녕하세요!") String targetSeg) {

  public static TranslationUnitVariantSummary from(TranslationUnitVariant variant) {
    return new TranslationUnitVariantSummary(variant.getTargetLang(), variant.getTargetSeg());
  }
}
