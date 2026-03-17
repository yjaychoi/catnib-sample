package com.catnib.poc.tm.domain.tu;

import com.catnib.poc.common.jpa.BaseEntity;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinColumns;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A translation unit within a translation memory.
 *
 * <p>Translation units are the fundamental building blocks of a translation memory. Each unit
 * contains a source language segment and one or more target language variants (translations).
 * Although this aggregate can hold multiple target variants, the TM engine still evaluates matches
 * as bilingual source/target language pairs.
 *
 * <h2>TM Engine Scope</h2>
 *
 * <p><strong>Important:</strong> The broader Catnib domain model supports multi-language projects
 * and pivot workflows, but the TM engine does <strong>not</strong> support pivot translation inside
 * a single translation memory. Translation memory remains a strictly bilingual resource: matching
 * and reuse happen per language pair. For a pivot workflow such as Korean -> English -> German, the
 * system must use one TM for Korean -> English and a separate TM for English -> German.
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
public class TranslationUnit extends BaseEntity {

  @Id private UUID id = UUID.randomUUID();

  @Column(name = "tm_id", nullable = false)
  private UUID tmId;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumns({
    @JoinColumn(
        name = "tm_id",
        referencedColumnName = "id",
        nullable = false,
        insertable = false,
        updatable = false),
    @JoinColumn(
        name = "tenant_id",
        referencedColumnName = "tenant_id",
        nullable = false,
        insertable = false,
        updatable = false)
  })
  private TranslationMemory translationMemory;

  @Column(name = "source_lang", nullable = false)
  private String sourceLang;

  @Column(name = "source_seg", nullable = false, columnDefinition = "TEXT")
  private String sourceSeg;

  @ElementCollection(fetch = FetchType.EAGER)
  @CollectionTable(
      name = "translation_unit_variants",
      joinColumns = {
        @JoinColumn(name = "tu_id", referencedColumnName = "id"),
        @JoinColumn(name = "tenant_id", referencedColumnName = "tenant_id")
      })
  private Set<TranslationUnitVariant> variants = new HashSet<>();

  @SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
  protected TranslationUnit() {}

  public TranslationUnit(
      TranslationMemory translationMemory,
      String sourceLang,
      String sourceSeg,
      Set<TranslationUnitVariant> variants) {
    this.translationMemory = translationMemory;
    this.tmId = translationMemory.getId();
    this.sourceLang = sourceLang;
    this.sourceSeg = sourceSeg;
    this.variants = new HashSet<>(variants);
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

  /** Updates the translation unit content and tracks the modifier. */
  public void update(String sourceSeg, Set<TranslationUnitVariant> variants) {
    this.sourceSeg = sourceSeg;
    this.variants = new HashSet<>(variants);
  }
}
