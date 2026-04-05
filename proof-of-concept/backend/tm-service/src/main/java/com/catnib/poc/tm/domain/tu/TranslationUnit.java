package com.catnib.poc.tm.domain.tu;

import com.catnib.poc.platform.jpa.BaseEntity;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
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
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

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

  @Column(name = "string_id", nullable = false, length = 191)
  private String stringId;

  @ElementCollection(fetch = FetchType.LAZY)
  @CollectionTable(
      name = "translation_unit_variants",
      joinColumns = {
        @JoinColumn(name = "tu_id", referencedColumnName = "id"),
        @JoinColumn(name = "tenant_id", referencedColumnName = "tenant_id")
      })
  private Set<TranslationUnitVariant> variants = new LinkedHashSet<>();

  @SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
  protected TranslationUnit() {}

  public TranslationUnit(
      TranslationMemory translationMemory,
      String sourceLang,
      String sourceSeg,
      Collection<TranslationUnitVariant> variants) {
    this(
        UUID.randomUUID(),
        translationMemory,
        fallbackStringId(sourceSeg),
        sourceLang,
        sourceSeg,
        variants);
  }

  public TranslationUnit(
      TranslationMemory translationMemory,
      String stringId,
      String sourceLang,
      String sourceSeg,
      Collection<TranslationUnitVariant> variants) {
    this(UUID.randomUUID(), translationMemory, stringId, sourceLang, sourceSeg, variants);
  }

  public static TranslationUnit withId(
      UUID id,
      TranslationMemory translationMemory,
      String sourceLang,
      String sourceSeg,
      Collection<TranslationUnitVariant> variants) {
    return new TranslationUnit(
        id, translationMemory, fallbackStringId(sourceSeg), sourceLang, sourceSeg, variants);
  }

  public static TranslationUnit withId(
      UUID id,
      TranslationMemory translationMemory,
      String stringId,
      String sourceLang,
      String sourceSeg,
      Collection<TranslationUnitVariant> variants) {
    return new TranslationUnit(id, translationMemory, stringId, sourceLang, sourceSeg, variants);
  }

  private TranslationUnit(
      UUID id,
      TranslationMemory translationMemory,
      String stringId,
      String sourceLang,
      String sourceSeg,
      Collection<TranslationUnitVariant> variants) {
    this.id = Objects.requireNonNull(id, "id must not be null");
    this.translationMemory =
        Objects.requireNonNull(translationMemory, "translationMemory must not be null");
    this.tmId = translationMemory.getId();
    this.stringId = validateStringId(stringId);
    applyNormalized(normalizeContent(sourceLang, sourceSeg, variants));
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

  public String getStringId() {
    return stringId;
  }

  public void setSourceSeg(String sourceSeg) {
    applyNormalized(normalizeContent(sourceLang, sourceSeg, variants));
  }

  public Set<TranslationUnitVariant> getVariants() {
    return variants.stream()
        .sorted(Comparator.comparing(TranslationUnitVariant::getTargetLang))
        .collect(
            Collectors.collectingAndThen(
                Collectors.toCollection(LinkedHashSet::new), Collections::unmodifiableSet));
  }

  public void setVariants(Collection<TranslationUnitVariant> variants) {
    applyNormalized(normalizeContent(sourceLang, sourceSeg, variants));
  }

  /** Updates the translation unit content and tracks the modifier. */
  public void update(String sourceSeg, Collection<TranslationUnitVariant> variants) {
    applyNormalized(normalizeContent(sourceLang, sourceSeg, variants));
  }

  private void applyNormalized(NormalizedContent normalizedContent) {
    this.sourceLang = normalizedContent.sourceLang();
    this.sourceSeg = normalizedContent.sourceSeg();
    if (this.variants == null) {
      this.variants = new LinkedHashSet<>();
    } else {
      this.variants.clear();
    }
    this.variants.addAll(normalizedContent.variants());
  }

  private static NormalizedContent normalizeContent(
      String sourceLang, String sourceSeg, Collection<TranslationUnitVariant> variants) {
    String canonicalSourceLang = LanguageTagCanonicalizer.canonicalize(sourceLang);
    String validatedSourceSeg = validateSourceSeg(sourceSeg);
    Collection<TranslationUnitVariant> rawVariants =
        Objects.requireNonNull(variants, "variants must not be null");
    if (rawVariants.isEmpty()) {
      throw new IllegalArgumentException("variants must not be empty");
    }

    TreeMap<String, TranslationUnitVariant> variantsByTargetLanguage = new TreeMap<>();
    for (TranslationUnitVariant variant : rawVariants) {
      TranslationUnitVariant normalizedVariant =
          Objects.requireNonNull(variant, "variant must not be null");
      TranslationUnitVariant existingVariant =
          variantsByTargetLanguage.putIfAbsent(
              normalizedVariant.getTargetLang(), normalizedVariant);
      if (existingVariant != null) {
        throw new IllegalArgumentException(
            "Duplicate canonical target language: " + normalizedVariant.getTargetLang());
      }
    }

    return new NormalizedContent(
        canonicalSourceLang,
        validatedSourceSeg,
        new LinkedHashSet<>(variantsByTargetLanguage.values()));
  }

  private static String validateSourceSeg(String sourceSeg) {
    Objects.requireNonNull(sourceSeg, "sourceSeg must not be null");
    if (sourceSeg.isBlank()) {
      throw new IllegalArgumentException("sourceSeg must not be blank");
    }
    return sourceSeg;
  }

  private static String validateStringId(String stringId) {
    Objects.requireNonNull(stringId, "stringId must not be null");
    String trimmed = stringId.trim();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException("stringId must not be blank");
    }
    if (trimmed.length() > 191) {
      throw new IllegalArgumentException("stringId must not exceed 191 characters");
    }
    return trimmed;
  }

  private static String fallbackStringId(String sourceSeg) {
    String normalized = validateSourceSeg(sourceSeg).trim().toLowerCase(java.util.Locale.ROOT);
    String slug =
        NON_ALPHANUMERIC
            .matcher(normalized)
            .replaceAll("_")
            .replaceAll("^_+", "")
            .replaceAll("_+$", "");
    if (slug.isEmpty()) {
      slug = "entry";
    }
    if (slug.length() > 48) {
      slug = slug.substring(0, 48);
    }
    return "manual_" + slug;
  }

  private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^a-z0-9]+");

  private record NormalizedContent(
      String sourceLang, String sourceSeg, LinkedHashSet<TranslationUnitVariant> variants) {}
}
