package com.catnib.poc.tm.domain.tm;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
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
 *   <li>Language Configuration - Each TM has a source language and one or more target languages
 *   <li>Translation Units - TM entries containing source/target segment pairs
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
 * <h2>Ownership</h2>
 *
 * <p>The {@code createdByUserId} field tracks the user who created this TM, obtained from the
 * authentication context.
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

  @ElementCollection
  @CollectionTable(
      name = "translation_memory_target_langs",
      joinColumns = @JoinColumn(name = "tm_id"))
  @Column(name = "target_lang")
  private Set<String> targetLangs = new HashSet<>();

  @Column(name = "created_by_user_id", nullable = false)
  private UUID createdByUserId;

  @Column(name = "updated_by_user_id", nullable = false)
  private UUID updatedByUserId;

  @Column(name = "created_at")
  private @Nullable Instant createdAt;

  @Column(name = "updated_at")
  private @Nullable Instant updatedAt;

  @org.hibernate.annotations.TenantId
  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
  protected TranslationMemory() {}

  @SuppressWarnings("NullAway.Init") // tenantId is set by Hibernate via @TenantId
  public TranslationMemory(
      String name, String sourceLang, Set<String> targetLangs, UUID createdByUserId) {
    this.name = name;
    this.sourceLang = sourceLang;
    this.targetLangs = new HashSet<>(targetLangs);
    this.createdByUserId = createdByUserId;
    this.updatedByUserId = createdByUserId;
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

  public Set<String> getTargetLangs() {
    return Set.copyOf(targetLangs);
  }

  public UUID getCreatedByUserId() {
    return createdByUserId;
  }

  public UUID getUpdatedByUserId() {
    return updatedByUserId;
  }

  public @Nullable Instant getCreatedAt() {
    return createdAt;
  }

  public @Nullable Instant getUpdatedAt() {
    return updatedAt;
  }

  public UUID getTenantId() {
    return tenantId;
  }

  @PrePersist
  void onCreate() {
    Instant now = Instant.now();
    if (createdAt == null) {
      createdAt = now;
    }
    if (updatedAt == null) {
      updatedAt = now;
    }
  }

  @jakarta.persistence.PreUpdate
  void onUpdate() {
    updatedAt = Instant.now();
  }
}

