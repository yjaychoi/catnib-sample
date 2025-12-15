package com.catnib.poc.tm.web.dto;

import com.catnib.poc.tm.domain.TranslationMemory;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request DTO for creating a translation memory.
 *
 * @param name the TM name
 * @param sourceLang the source language code (BCP 47)
 * @param targetLang the target language code (BCP 47)
 */
@Schema(description = "Request payload for creating a new translation memory")
public record TranslationMemoryRequest(
    @Schema(description = "Name of the translation memory", example = "Product Manual TM")
        @NotBlank(message = "Name is required")
        @Size(max = 255, message = "Name must not exceed 255 characters")
        String name,
    @Schema(description = "Source language code (BCP 47 format)", example = "en-US")
        @NotBlank(message = "Source language is required")
        @Size(max = 10, message = "Language code must not exceed 10 characters")
        String sourceLang,
    @Schema(description = "Target language code (BCP 47 format)", example = "ko-KR")
        @NotBlank(message = "Target language is required")
        @Size(max = 10, message = "Language code must not exceed 10 characters")
        String targetLang) {

  /** Example instance for OpenAPI documentation. */
  public static final TranslationMemoryRequest EXAMPLE =
      new TranslationMemoryRequest("Product Manual TM", "en-US", "ko-KR");

  /** Converts this request to a domain entity. */
  public TranslationMemory toEntity() {
    return new TranslationMemory(name, sourceLang, targetLang);
  }
}
