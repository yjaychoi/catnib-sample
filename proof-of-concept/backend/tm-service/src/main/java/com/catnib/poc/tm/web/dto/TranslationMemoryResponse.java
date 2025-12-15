package com.catnib.poc.tm.web.dto;

import com.catnib.poc.tm.domain.TranslationMemory;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Response DTO for translation memory data.
 *
 * @param id the unique TM identifier
 * @param name the TM name
 * @param sourceLang the source language code
 * @param targetLang the target language code
 * @param createdAt when the TM was created
 */
@Schema(description = "Translation memory data returned from the API")
public record TranslationMemoryResponse(
    @Schema(
            description = "Unique translation memory identifier",
            example = "660e8400-e29b-41d4-a716-446655440001")
        UUID id,
    @Schema(description = "Name of the translation memory", example = "Product Manual TM")
        String name,
    @Schema(description = "Source language code (BCP 47 format)", example = "en-US")
        String sourceLang,
    @Schema(description = "Target language code (BCP 47 format)", example = "ko-KR")
        String targetLang,
    @Schema(
            description = "When the translation memory was created",
            example = "2024-01-15T10:30:00Z")
        @Nullable Instant createdAt) {

  /** Example instance for OpenAPI documentation. */
  public static final TranslationMemoryResponse EXAMPLE =
      new TranslationMemoryResponse(
          UUID.fromString("660e8400-e29b-41d4-a716-446655440001"),
          "Product Manual TM",
          "en-US",
          "ko-KR",
          Instant.parse("2024-01-15T10:30:00Z"));

  /** Creates a response from a domain entity. */
  public static TranslationMemoryResponse fromEntity(TranslationMemory entity) {
    return new TranslationMemoryResponse(
        entity.getId(),
        entity.getName(),
        entity.getSourceLang(),
        entity.getTargetLang(),
        entity.getCreatedAt());
  }
}
