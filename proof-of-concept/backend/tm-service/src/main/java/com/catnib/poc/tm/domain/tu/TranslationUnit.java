package com.catnib.poc.tm.domain.tu;

import com.catnib.poc.tm.domain.tm.TranslationMemory;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A translation unit within a translation memory.
 *
 * <p>Translation units are the fundamental building blocks of a translation memory. Each unit
 * contains a source language segment and one or more target language variants (translations).
 *
 * <h2>Data Model Note</h2>
 *
 * <p><strong>NOTE:</strong> This data model uses a traditional TM structure (source segment +
 * target variants) which is incompatible with the project's eventual multi-language pivot workflow.
 * This model is intended for the proof-of-concept stage only. A pivot-based model would treat all
 * language segments as equivalent rather than having a designated "source".
 *
 * <h2>Ownership</h2>
 *
 * <p>The {@code createdByUserId} field tracks the user who created this translation unit, obtained
 * from the authentication context.
 *
 * @see TranslationMemory
 * @see TranslationUnitVariant
 */
@Entity
@Table(name = "translation_units")
public class TranslationUnit {

  @Id private UUID id = UUID.randomUUID();

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "tm_id", nullable = false)
  private TranslationMemory translationMemory;

  @Column(name = "source_lang", nullable = false)
  private String sourceLang;

  @Column(name = "source_seg", nullable = false, columnDefinition = "TEXT")
  private String sourceSeg;

  @ElementCollection(fetch = FetchType.EAGER)
  @CollectionTable(name = "translation_unit_variants", joinColumns = @JoinColumn(name = "tu_id"))
  private Set<TranslationUnitVariant> variants = new HashSet<>();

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
  protected TranslationUnit() {}

  @SuppressWarnings("NullAway.Init") // tenantId is set by Hibernate via @TenantId
  public TranslationUnit(
      TranslationMemory translationMemory,
      String sourceLang,
      String sourceSeg,
      Set<TranslationUnitVariant> variants,
      UUID createdByUserId) {
    this.translationMemory = translationMemory;
    this.sourceLang = sourceLang;
    this.sourceSeg = sourceSeg;
    this.variants = new HashSet<>(variants);
    this.createdByUserId = createdByUserId;
    this.updatedByUserId = createdByUserId;
  }

  public UUID getId() {
    return id;
  }

  public TranslationMemory getTranslationMemory() {
    return translationMemory;
  }

  public String getSourceLang() {
    return sourceLang;
  }

  public String getSourceSeg() {
    return sourceSeg;
  }

  public void setSourceSeg(String sourceSeg) {
    this.sourceSeg = sourceSeg;
  }

  public Set<TranslationUnitVariant> getVariants() {
    return Set.copyOf(variants);
  }

  public void setVariants(Set<TranslationUnitVariant> variants) {
    this.variants = new HashSet<>(variants);
  }

  public UUID getCreatedByUserId() {
    return createdByUserId;
  }

  public UUID getUpdatedByUserId() {
    return updatedByUserId;
  }

  public void setUpdatedByUserId(UUID updatedByUserId) {
    this.updatedByUserId = updatedByUserId;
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

  /** Updates the translation unit content and tracks the modifier. */
  public void update(String sourceSeg, Set<TranslationUnitVariant> variants, UUID updatedByUserId) {
    this.sourceSeg = sourceSeg;
    this.variants = new HashSet<>(variants);
    this.updatedByUserId = updatedByUserId;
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

