package com.catnib.poc.tm.dto.tm;

import com.catnib.poc.common.validation.Bcp47LanguageCode;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import com.catnib.poc.tm.validation.UniqueCanonicalLanguageTags;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Command for creating a new translation memory.
 *
 * <p>This is a protocol-agnostic DTO with validation that can be used by REST (directly) or gRPC
 * (mapped from proto).
 */
@Schema(description = "Command to create a new translation memory")
public record CreateTranslationMemoryCommand(
    @Schema(description = "Name of the translation memory", example = "Product Manual TM")
        @NotBlank(message = "Name is required")
        @Size(max = 255, message = "Name must not exceed 255 characters")
        String name,
    @Schema(description = "Source language code (BCP 47 format)", example = "en-US")
        @NotBlank(message = "Source language is required")
        @Size(max = 12, message = "Language code must not exceed 12 characters")
        @Bcp47LanguageCode
        String sourceLang,
    @Schema(
            description = "Target language codes (BCP 47 format)",
            example = "[\"ko-KR\", \"ja-JP\"]")
        @NotEmpty(message = "At least one target language is required")
        @UniqueCanonicalLanguageTags
        Set<@NotBlank @Size(max = 12) @Bcp47LanguageCode String> targetLangs) {

  /** Returns source language in canonical BCP 47 format. */
  public String canonicalSourceLang() {
    return LanguageTagCanonicalizer.canonicalize(sourceLang);
  }

  /** Returns target languages in canonical BCP 47 format. */
  public Set<String> canonicalTargetLangs() {
    LinkedHashSet<String> canonical = new LinkedHashSet<>();
    for (String targetLang : targetLangs) {
      canonical.add(LanguageTagCanonicalizer.canonicalize(targetLang));
    }
    return Set.copyOf(canonical);
  }

  /** Converts this command to a domain entity. */
  public TranslationMemory toEntity() {
    return new TranslationMemory(name, canonicalSourceLang(), canonicalTargetLangs());
  }
}
