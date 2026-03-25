package com.catnib.poc.tm.domain.tu;

import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.Objects;

/**
 * A translation variant for a specific target language within a translation unit.
 *
 * <p>This is a value object embedded within {@link TranslationUnit}. Each variant contains the
 * translated text for one target language.
 */
@Embeddable
public class TranslationUnitVariant {

  @Column(name = "target_lang", nullable = false)
  private String targetLang;

  @Column(name = "target_seg", nullable = false, columnDefinition = "TEXT")
  private String targetSeg;

  @SuppressWarnings("NullAway.Init") // JPA requires no-arg constructor
  protected TranslationUnitVariant() {}

  public TranslationUnitVariant(String targetLang, String targetSeg) {
    this.targetLang = LanguageTagCanonicalizer.canonicalize(targetLang);
    this.targetSeg = validateTargetSeg(targetSeg);
  }

  public String getTargetLang() {
    return targetLang;
  }

  public String getTargetSeg() {
    return targetSeg;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof TranslationUnitVariant that)) return false;
    return Objects.equals(targetLang, that.targetLang);
  }

  @Override
  public int hashCode() {
    return Objects.hash(targetLang);
  }

  private static String validateTargetSeg(String targetSeg) {
    Objects.requireNonNull(targetSeg, "targetSeg must not be null");
    if (targetSeg.isBlank()) {
      throw new IllegalArgumentException("targetSeg must not be blank");
    }
    return targetSeg;
  }
}
