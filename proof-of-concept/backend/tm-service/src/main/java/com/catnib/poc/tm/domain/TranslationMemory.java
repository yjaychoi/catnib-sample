package com.catnib.poc.tm.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "translation_memories")
public class TranslationMemory {

    @Id
    private UUID id;

    @NotBlank(message = "Name is required")
    @Size(max = 255, message = "Name must not exceed 255 characters")
    @Column(nullable = false)
    private String name;

    @NotBlank(message = "Source language is required")
    @Size(max = 10, message = "Language code must not exceed 10 characters")
    @Column(name = "source_lang", nullable = false)
    private String sourceLang;

    @NotBlank(message = "Target language is required")
    @Size(max = 10, message = "Language code must not exceed 10 characters")
    @Column(name = "target_lang", nullable = false)
    private String targetLang;

    @Column(name = "created_at")
    private Instant createdAt;

    protected TranslationMemory() {
    }

    public TranslationMemory(UUID id, String name, String sourceLang, String targetLang) {
        this.id = id;
        this.name = name;
        this.sourceLang = sourceLang;
        this.targetLang = targetLang;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getSourceLang() {
        return sourceLang;
    }

    public String getTargetLang() {
        return targetLang;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @PrePersist
    void onCreate() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
