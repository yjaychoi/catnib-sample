package com.catnib.poc.tm.dto.tm;

import com.catnib.poc.tm.domain.tm.TranslationMemory;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Summary view of a translation memory for API responses.
 *
 * <p>This is an embeddable DTO that can be included in other response DTOs.
 */
@Schema(description = "Translation memory summary")
public record TranslationMemorySummary(
    @Schema(
            description = "Unique translation memory identifier",
            example = "660e8400-e29b-41d4-a716-446655440001")
        UUID id,
    @Schema(description = "Name of the translation memory", example = "Product Manual TM")
        String name,
    @Schema(description = "Source language code (BCP 47 format)", example = "en-US")
        String sourceLang,
    @Schema(
            description = "Target language codes (BCP 47 format)",
            example = "[\"ko-KR\", \"ja-JP\"]")
        Set<String> targetLangs,
    @Schema(
            description = "User ID of the TM creator",
            example = "00000000-0000-0000-0000-000000000001")
        UUID createdByUserId,
    @Schema(
            description = "User ID of the user who last updated the TM",
            example = "00000000-0000-0000-0000-000000000001")
        UUID updatedByUserId,
    @Schema(
            description = "When the translation memory was created",
            example = "2024-01-15T10:30:00Z")
        Instant createdAt,
    @Schema(
            description = "When the translation memory was last updated",
            example = "2024-01-16T14:45:00Z")
        Instant updatedAt) {

  public TranslationMemorySummary {
    targetLangs =
        Objects.requireNonNull(targetLangs, "targetLangs must not be null").stream()
            .sorted()
            .collect(
                Collectors.collectingAndThen(
                    Collectors.toCollection(LinkedHashSet::new), Collections::unmodifiableSet));
  }

  /** Creates a summary from a domain entity. */
  public static TranslationMemorySummary from(TranslationMemory entity) {
    return from(entity, entity.getTargetLangs());
  }

  /** Creates a summary for list paths using explicitly batch-loaded target languages. */
  public static TranslationMemorySummary from(TranslationMemory entity, Set<String> targetLangs) {
    return new TranslationMemorySummary(
        entity.getId(),
        entity.getName(),
        entity.getSourceLang(),
        targetLangs,
        entity.getCreatedByUserId(),
        entity.getUpdatedByUserId(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }
}
