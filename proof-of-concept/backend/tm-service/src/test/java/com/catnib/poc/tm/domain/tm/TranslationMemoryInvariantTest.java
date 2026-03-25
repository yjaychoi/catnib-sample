package com.catnib.poc.tm.domain.tm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TranslationMemoryInvariantTest {

  @Test
  void constructorRejectsBlankName() {
    assertThatThrownBy(() -> new TranslationMemory(" ", "en-US", List.of("ko-KR")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("name");
  }

  @Test
  void constructorRejectsBlankSourceLanguage() {
    assertThatThrownBy(() -> new TranslationMemory("TM", " ", List.of("ko-KR")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Language tag");
  }

  @Test
  void constructorRejectsEmptyTargetLanguages() {
    assertThatThrownBy(() -> new TranslationMemory("TM", "en-US", List.of()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("targetLangs");
  }

  @Test
  void constructorRejectsDuplicateCanonicalTargetLanguages() {
    assertThatThrownBy(() -> new TranslationMemory("TM", "en-US", List.of("ko-KR", "ko-kr")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Duplicate canonical target language");
  }

  @Test
  void constructorCanonicalizesSourceAndTargetLanguages() {
    TranslationMemory translationMemory =
        TranslationMemory.withId(UUID.randomUUID(), "TM", "EN-us", List.of("ko-kr", "JA-jp"));

    assertThat(translationMemory.getSourceLang()).isEqualTo("en-US");
    assertThat(translationMemory.getTargetLangs()).containsExactly("ja-JP", "ko-KR");
  }
}
