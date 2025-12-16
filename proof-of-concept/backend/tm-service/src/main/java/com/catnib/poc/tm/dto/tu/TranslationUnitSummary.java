package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.tm.domain.tu.TranslationUnit;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Summary view of a translation unit for API responses.
 *
 * <p>Includes all variants embedded in the response.
 */
@Schema(description = "Translation unit summary with all variants")
public record TranslationUnitSummary(
    @Schema(
            description = "Unique translation unit identifier",
            example = "770e8400-e29b-41d4-a716-446655440002")
        UUID id,
    @Schema(description = "ID of the parent translation memory") UUID tmId,
    @Schema(description = "Source language code (BCP 47 format)", example = "en-US")
        String sourceLang,
    @Schema(description = "Source segment text", example = "Hello, world!") String sourceSeg,
    @Schema(description = "Target language translations")
        Set<TranslationUnitVariantSummary> variants,
    @Schema(description = "When the translation unit was created", example = "2024-01-15T10:30:00Z")
        @Nullable Instant createdAt) {

  /** Creates a summary from a domain entity. */
  public static TranslationUnitSummary from(TranslationUnit entity) {
    Set<TranslationUnitVariantSummary> variantSummaries =
        entity.getVariants().stream()
            .map(v -> new TranslationUnitVariantSummary(v.getTargetLang(), v.getTargetSeg()))
            .collect(Collectors.toSet());

    return new TranslationUnitSummary(
        entity.getId(),
        entity.getTranslationMemory().getId(),
        entity.getSourceLang(),
        entity.getSourceSeg(),
        variantSummaries,
        entity.getCreatedAt());
  }
}
