package com.catnib.poc.tm.domain.tm;

import com.catnib.poc.platform.jpa.BaseEntity;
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
 * A translation memory that stores previously translated bilingual segments for reuse.
 *
 * <p>TranslationMemory is the aggregate root for one source language and its configured target
 * languages. The aggregate can hold multiple target-language codes, but lookup/matching still runs
 * per bilingual source/target pair rather than as a pivot-aware graph.
 *
 * <h2>Domain Model Role</h2>
 *
 * <ul>
 *   <li>Language configuration for one TM resource
 *   <li>Parent aggregate for {@code TranslationUnit} rows
 *   <li>Ownership root for TM-scoped authorization and auditing
 * </ul>
 *
 * <p>Pivot workflows are orchestrated above the TM engine. Korean -> English -> German therefore
 * uses two TMs, not one pivot-aware aggregate.
 *
 * <h2>Storage</h2>
 *
 * <p>Desktop uses SQLite with FTS5 plus sqlean regex support. SaaS uses PostgreSQL with the TM
 * repository search stack (`pg_trgm` and `omni_regex`) for the same bilingual matching contract.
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
