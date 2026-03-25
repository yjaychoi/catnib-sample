package com.catnib.poc.tm.dto.tu;

import com.catnib.poc.tm.domain.tu.TranslationUnit;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListItem;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Summary view of a translation unit for API responses.
 *
 * <p>Includes all variants embedded in the response. Uses the domain value object {@link
 * TranslationUnitVariant} directly since it is an embeddable value object (not an entity).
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
    @Schema(description = "Target language translations") Set<TranslationUnitVariant> variants,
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
            .sorted(Comparator.comparing(TranslationUnitVariant::getTargetLang))
            .collect(
                Collectors.collectingAndThen(
                    Collectors.toCollection(LinkedHashSet::new), Collections::unmodifiableSet));
  }

  /** Creates a summary from a domain entity. */
  public static TranslationUnitSummary from(TranslationUnit entity) {
    return fromQueryItem(
        new TranslationUnitListItem(
            entity.getId(),
            entity.getTranslationMemory().getId(),
            entity.getSourceLang(),
            entity.getSourceSeg(),
            entity.getVariants(),
            entity.getCreatedByUserId(),
            entity.getUpdatedByUserId(),
            entity.getCreatedAt(),
            entity.getUpdatedAt()));
  }

  /** Creates a summary from a transport-neutral query item. */
  public static TranslationUnitSummary fromQueryItem(TranslationUnitListItem item) {
    return new TranslationUnitSummary(
        item.id(),
        item.tmId(),
        item.sourceLang(),
        item.sourceSeg(),
        item.variants(),
        item.createdByUserId(),
        item.updatedByUserId(),
        item.createdAt(),
        item.updatedAt());
  }
}
