package com.catnib.poc.tm.web.dto;

import com.catnib.poc.tm.domain.TranslationMemory;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Response DTO for translation memory data. */
public record TranslationMemoryResponse(
        UUID id, String name, String sourceLang, String targetLang, @Nullable Instant createdAt) {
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
