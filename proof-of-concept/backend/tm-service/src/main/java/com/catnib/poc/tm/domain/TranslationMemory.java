package com.catnib.poc.tm.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "translation_memories")
public class TranslationMemory {

    @Id private UUID id = UUID.randomUUID();

    @Column(nullable = false)
    private String name;

    @Column(name = "source_lang", nullable = false)
    private String sourceLang;

    @Column(name = "target_lang", nullable = false)
    private String targetLang;

    @Column(name = "created_at")
    private @Nullable Instant createdAt;

    @SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
    protected TranslationMemory() {}

    public TranslationMemory(String name, String sourceLang, String targetLang) {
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

    public @Nullable Instant getCreatedAt() {
        return createdAt;
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
