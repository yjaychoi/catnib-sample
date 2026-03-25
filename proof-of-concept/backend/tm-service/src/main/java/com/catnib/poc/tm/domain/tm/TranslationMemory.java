package com.catnib.poc.tm.domain.tm;

import com.catnib.poc.common.jpa.BaseEntity;
import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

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
 *   <li>Language Configuration - The current aggregate can record one source language and multiple
 *       configured target languages, but TM matching is still executed as bilingual source/target
 *       pairs
 *   <li>Translation Units - TM entries containing source/target segment pairs
 *   <li>Fuzzy Matching - TMs support approximate matching (e.g., 85% match) for similar segments
 * </ul>
 *
 * <p><strong>Important:</strong> Pivot workflows are orchestrated above the TM engine. A
 * translation memory must still be treated as a bilingual resource at runtime. For example, Korean
 * -> English -> German requires separate Korean -> English and English -> German TMs rather than
 * one pivot-aware TM.
 *
 * <h2>Storage Strategy</h2>
 *
 * <p>TMs use profile-specific storage:
 *
 * <ul>
 *   <li>Desktop: SQLite with FTS5 and sqlean regex support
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
public class TranslationMemory extends BaseEntity {

  @Id private UUID id = UUID.randomUUID();

  @Column(nullable = false)
  private String name;

  @Column(name = "source_lang", nullable = false)
  private String sourceLang;

  @ElementCollection
  @CollectionTable(
      name = "translation_memory_target_langs",
      joinColumns = {
        @JoinColumn(name = "tm_id", referencedColumnName = "id"),
        @JoinColumn(name = "tenant_id", referencedColumnName = "tenant_id")
      })
  @Column(name = "target_lang")
  private Set<String> targetLangs = new LinkedHashSet<>();

  @SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
  protected TranslationMemory() {}

  public TranslationMemory(String name, String sourceLang, Collection<String> targetLangs) {
    this(UUID.randomUUID(), name, sourceLang, targetLangs);
  }

  public static TranslationMemory withId(
      UUID id, String name, String sourceLang, Collection<String> targetLangs) {
    return new TranslationMemory(id, name, sourceLang, targetLangs);
  }

  private TranslationMemory(
      UUID id, String name, String sourceLang, Collection<String> targetLangs) {
    this.id = Objects.requireNonNull(id, "id must not be null");
    this.name = validateName(name);
    this.sourceLang = LanguageTagCanonicalizer.canonicalize(sourceLang);
    this.targetLangs = normalizeTargetLangs(targetLangs);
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
    return targetLangs.stream()
        .sorted()
        .collect(
            Collectors.collectingAndThen(
                Collectors.toCollection(LinkedHashSet::new), Collections::unmodifiableSet));
  }

  private static String validateName(String name) {
    Objects.requireNonNull(name, "name must not be null");
    if (name.isBlank()) {
      throw new IllegalArgumentException("name must not be blank");
    }
    return name;
  }

  private static Set<String> normalizeTargetLangs(Collection<String> targetLangs) {
    Collection<String> rawTargetLangs =
        Objects.requireNonNull(targetLangs, "targetLangs must not be null");
    if (rawTargetLangs.isEmpty()) {
      throw new IllegalArgumentException("targetLangs must not be empty");
    }
    LinkedHashSet<String> canonicalTargetLangs = new LinkedHashSet<>();
    for (String targetLang : rawTargetLangs) {
      String canonicalTargetLang = LanguageTagCanonicalizer.canonicalize(targetLang);
      if (!canonicalTargetLangs.add(canonicalTargetLang)) {
        throw new IllegalArgumentException(
            "Duplicate canonical target language: " + canonicalTargetLang);
      }
    }
    return canonicalTargetLangs;
  }
}
