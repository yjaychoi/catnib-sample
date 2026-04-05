package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListItem;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Schema(description = "Translation unit summary with all variants")
public record TranslationUnitSummary(
    @Schema(
            description = "Unique translation unit identifier",
            example = "770e8400-e29b-41d4-a716-446655440002")
        UUID id,
    @Schema(description = "ID of the parent translation memory") UUID tmId,
    @Schema(
            description =
                "Stable user-facing entry identifier carried from the imported string identity "
                    + "when available",
            example = "tm_legal_contact_support")
        String stringId,
    @Schema(description = "Source language code (BCP 47 format)", example = "en-US")
        String sourceLang,
    @Schema(description = "Source segment text", example = "Hello, world!") String sourceSeg,
    @Schema(description = "Target language translations")
        List<TranslationUnitVariantSummary> variants,
    @Schema(
            description = "User ID of the TU creator",
            example = "00000000-0000-0000-0000-000000000001")
        UUID createdByUserId,
    @Schema(
            description = "User ID of the user who last updated the TU",
            example = "00000000-0000-0000-0000-000000000001")
        UUID updatedByUserId,
    @Schema(description = "When the translation unit was created", example = "2024-01-15T10:30:00Z")
        Instant createdAt,
    @Schema(
            description = "When the translation unit was last updated",
            example = "2024-01-16T14:45:00Z")
        Instant updatedAt) {

  public TranslationUnitSummary {
    variants =
        Objects.requireNonNull(variants, "variants must not be null").stream()
            .sorted(Comparator.comparing(TranslationUnitVariantSummary::targetLang))
            .toList();
  }

  public static TranslationUnitSummary from(TranslationUnit entity) {
    return fromQueryItem(
        new TranslationUnitListItem(
            entity.getId(),
            entity.getTranslationMemory().getId(),
            entity.getStringId(),
            entity.getSourceLang(),
            entity.getSourceSeg(),
            entity.getVariants(),
            entity.getCreatedByUserId(),
            entity.getUpdatedByUserId(),
            entity.getCreatedAt(),
            entity.getUpdatedAt()));
  }

  public static TranslationUnitSummary fromQueryItem(TranslationUnitListItem item) {
    return new TranslationUnitSummary(
        item.id(),
        item.tmId(),
        item.stringId(),
        item.sourceLang(),
        item.sourceSeg(),
        item.variants().stream().map(TranslationUnitVariantSummary::from).toList(),
        item.createdByUserId(),
        item.updatedByUserId(),
        item.createdAt(),
        item.updatedAt());
  }
}
