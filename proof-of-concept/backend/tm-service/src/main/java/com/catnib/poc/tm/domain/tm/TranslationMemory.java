package com.catnib.poc.tm.domain.tm;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A translation memory database that stores previously translated segments for reuse.
 *
 * <p>Translation Memory (TM) is a core concept in Computer-Assisted Translation. It stores
 * source-target segment pairs from completed translations, enabling translators to leverage past
 * work. When a new segment matches (exactly or partially) an existing TM entry, the translator can
 * reuse or adapt the previous translation.
 *
 * <h2>Domain Model Role</h2>
 *
 * <p>TranslationMemory defines the container for translation pairs. Key concepts:
 *
 * <ul>
 *   <li>Language Pair - Each TM has a fixed source and target language (e.g., en→es)
 *   <li>Segments - Future phases will add TM entries containing source/target text pairs
 *   <li>Fuzzy Matching - TMs support approximate matching (e.g., 85% match) for similar segments
 * </ul>
 *
 * <h2>Storage Strategy</h2>
 *
 * <p>TMs use profile-specific storage:
 *
 * <ul>
 *   <li>Desktop: SQLite with MapDB for n-gram indexing
 *   <li>SaaS: PostgreSQL with pg_trgm for fuzzy search
 * </ul>
 *
 * @see TranslationMemoryRepository
 * @see TranslationMemorySpecifications
 */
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
