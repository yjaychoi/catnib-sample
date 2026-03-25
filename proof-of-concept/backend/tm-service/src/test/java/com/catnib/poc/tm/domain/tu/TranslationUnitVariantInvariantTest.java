package com.catnib.poc.tm.domain.tu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class TranslationUnitVariantInvariantTest {

  @Test
  void constructorRejectsBlankTargetLanguage() {
    assertThatThrownBy(() -> new TranslationUnitVariant(" ", "Target"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Language tag");
  }

  @Test
  void constructorRejectsBlankTargetSegment() {
    assertThatThrownBy(() -> new TranslationUnitVariant("ko-KR", " "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("targetSeg");
  }

  @Test
  void constructorCanonicalizesTargetLanguage() {
    TranslationUnitVariant variant = new TranslationUnitVariant("ko-kr", "안녕");

    assertThat(variant.getTargetLang()).isEqualTo("ko-KR");
  }

  @Test
  void equalityAndHashCodeUseCanonicalTargetLanguage() {
    TranslationUnitVariant first = new TranslationUnitVariant("ko-KR", "하나");
    TranslationUnitVariant second = new TranslationUnitVariant("ko-kr", "둘");

    assertThat(first).isEqualTo(second);
    assertThat(first.hashCode()).isEqualTo(second.hashCode());
  }
}
