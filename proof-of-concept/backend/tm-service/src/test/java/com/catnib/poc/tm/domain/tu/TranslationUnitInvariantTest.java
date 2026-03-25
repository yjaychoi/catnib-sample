package com.catnib.poc.tm.domain.tu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.tm.domain.tm.TranslationMemory;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TranslationUnitInvariantTest {

  @Test
  void constructorRejectsNullTranslationMemory() {
    assertThatThrownBy(
            () ->
                TranslationUnit.withId(
                    UUID.randomUUID(),
                    nullTranslationMemory(),
                    "en-US",
                    "Source",
                    List.of(new TranslationUnitVariant("ko-KR", "대상"))))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("translationMemory");
  }

  @Test
  void constructorRejectsBlankSourceSegment() {
    TranslationMemory translationMemory =
        new TranslationMemory("TM", "en-US", List.of("ko-KR", "ja-JP"));

    assertThatThrownBy(
            () ->
                new TranslationUnit(
                    translationMemory,
                    "en-US",
                    " ",
                    List.of(new TranslationUnitVariant("ko-KR", "대상"))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("sourceSeg");
  }

  @Test
  void constructorRejectsEmptyVariants() {
    TranslationMemory translationMemory =
        new TranslationMemory("TM", "en-US", List.of("ko-KR", "ja-JP"));

    assertThatThrownBy(() -> new TranslationUnit(translationMemory, "en-US", "Source", List.of()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("variants");
  }

  @Test
  void constructorRejectsDuplicateCanonicalVariantLanguages() {
    TranslationMemory translationMemory =
        new TranslationMemory("TM", "en-US", List.of("ko-KR", "ja-JP"));

    assertThatThrownBy(
            () ->
                new TranslationUnit(
                    translationMemory,
                    "en-US",
                    "Source",
                    List.of(
                        new TranslationUnitVariant("ko-KR", "하나"),
                        new TranslationUnitVariant("ko-kr", "둘"))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Duplicate canonical target language");
  }

  @Test
  void constructorCanonicalizesAndOrdersVariantsDeterministically() {
    TranslationMemory translationMemory =
        new TranslationMemory("TM", "en-US", List.of("ko-KR", "ja-JP"));

    TranslationUnit translationUnit =
        TranslationUnit.withId(
            UUID.randomUUID(),
            translationMemory,
            "EN-us",
            "Source",
            List.of(
                new TranslationUnitVariant("ko-kr", "한국어"),
                new TranslationUnitVariant("JA-jp", "日本語")));

    assertThat(translationUnit.getSourceLang()).isEqualTo("en-US");
    assertThat(translationUnit.getVariants())
        .extracting(TranslationUnitVariant::getTargetLang)
        .containsExactly("ja-JP", "ko-KR");
  }

  @Test
  void updateRoutesThroughTheSameValidationAndOrderingRules() {
    TranslationMemory translationMemory =
        new TranslationMemory("TM", "en-US", List.of("ko-KR", "ja-JP"));
    TranslationUnit translationUnit =
        new TranslationUnit(
            translationMemory,
            "en-US",
            "Original",
            List.of(new TranslationUnitVariant("ko-KR", "원래")));

    translationUnit.update(
        "Updated",
        List.of(
            new TranslationUnitVariant("JA-jp", "更新"), new TranslationUnitVariant("ko-kr", "수정")));

    assertThat(translationUnit.getSourceSeg()).isEqualTo("Updated");
    assertThat(translationUnit.getVariants())
        .extracting(TranslationUnitVariant::getTargetLang)
        .containsExactly("ja-JP", "ko-KR");
  }

  @SuppressWarnings("NullAway")
  private static TranslationMemory nullTranslationMemory() {
    return null;
  }
}
