package com.catnib.poc.tm.domain.tu;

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
    this.targetLang = targetLang;
    this.targetSeg = targetSeg;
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
    return Objects.equals(targetLang, that.targetLang) && Objects.equals(targetSeg, that.targetSeg);
  }

  @Override
  public int hashCode() {
    return Objects.hash(targetLang, targetSeg);
  }
}
