package com.catnib.poc.tm.dto.tu;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Summary view of a translation unit variant for API responses.
 *
 * @param targetLang the target language code
 * @param targetSeg the translated segment text
 */
@Schema(description = "Translation unit variant (target language translation)")
public record TranslationUnitVariantSummary(
    @Schema(description = "Target language code (BCP 47 format)", example = "ko-KR")
        String targetLang,
    @Schema(description = "Translated segment text", example = "안녕하세요, 세계!") String targetSeg) {}
