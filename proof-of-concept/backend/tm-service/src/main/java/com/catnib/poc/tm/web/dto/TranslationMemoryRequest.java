package com.catnib.poc.tm.web.dto;

import com.catnib.poc.tm.domain.TranslationMemory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request DTO for creating a translation memory. */
public record TranslationMemoryRequest(
        @NotBlank(message = "Name is required")
                @Size(max = 255, message = "Name must not exceed 255 characters")
                String name,
        @NotBlank(message = "Source language is required")
                @Size(max = 10, message = "Language code must not exceed 10 characters")
                String sourceLang,
        @NotBlank(message = "Target language is required")
                @Size(max = 10, message = "Language code must not exceed 10 characters")
                String targetLang) {
    /** Converts this request to a domain entity. */
    public TranslationMemory toEntity() {
        return new TranslationMemory(name, sourceLang, targetLang);
    }
}
