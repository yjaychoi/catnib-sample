package com.catnib.poc.platform.validation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for {@link Bcp47LanguageCodeValidator}.
 *
 * <p>Validates that the validator correctly accepts language-region format and rejects invalid
 * formats including script and variant subtags.
 */
@DisplayName("Bcp47LanguageCodeValidator")
class Bcp47LanguageCodeValidatorTest {

  private Bcp47LanguageCodeValidator validator;

  @BeforeEach
  void setUp() {
    validator = new Bcp47LanguageCodeValidator();
  }

  @Test
  @DisplayName("should accept null value (let @NotBlank handle it)")
  void shouldAcceptNull() {
    assertThat(validator.isValid(null, null)).isTrue();
  }

  @Test
  @DisplayName("should accept blank value (let @NotBlank handle it)")
  void shouldAcceptBlank() {
    assertThat(validator.isValid("", null)).isTrue();
    assertThat(validator.isValid("   ", null)).isTrue();
  }

  @ParameterizedTest
  @DisplayName("should accept valid 2-letter language codes")
  @ValueSource(strings = {"en", "ko", "zh", "ja", "de", "fr", "es"})
  void shouldAcceptTwoLetterLanguage(String code) {
    assertThat(validator.isValid(code, null)).isTrue();
  }

  @ParameterizedTest
  @DisplayName("should accept valid 3-letter language codes")
  @ValueSource(strings = {"eng", "kor", "zho", "jpn", "deu"})
  void shouldAcceptThreeLetterLanguage(String code) {
    assertThat(validator.isValid(code, null)).isTrue();
  }

  @ParameterizedTest
  @DisplayName("should accept valid language-region pairs (2-letter region)")
  @ValueSource(strings = {"en-US", "en-GB", "ko-KR", "zh-CN", "zh-TW", "ja-JP", "de-DE", "fr-FR"})
  void shouldAcceptLanguageWithTwoLetterRegion(String code) {
    assertThat(validator.isValid(code, null)).isTrue();
  }

  @ParameterizedTest
  @DisplayName("should accept valid language-region pairs (3-digit UN M.49 region)")
  @ValueSource(strings = {"es-419", "en-001", "ar-001"})
  void shouldAcceptLanguageWithThreeDigitRegion(String code) {
    assertThat(validator.isValid(code, null)).isTrue();
  }

  @ParameterizedTest
  @DisplayName("should reject language codes with script subtag")
  @ValueSource(strings = {"zh-Hant", "zh-Hans", "sr-Latn", "sr-Cyrl", "zh-Hant-TW"})
  void shouldRejectScriptSubtag(String code) {
    assertThat(validator.isValid(code, null)).isFalse();
  }

  @ParameterizedTest
  @DisplayName("should reject language codes with variant subtag")
  @ValueSource(strings = {"sl-rozaj", "de-1901", "en-scotland"})
  void shouldRejectVariantSubtag(String code) {
    assertThat(validator.isValid(code, null)).isFalse();
  }

  @ParameterizedTest
  @DisplayName("should reject invalid format using underscore")
  @ValueSource(strings = {"en_US", "ko_KR", "zh_CN"})
  void shouldRejectUnderscoreFormat(String code) {
    assertThat(validator.isValid(code, null)).isFalse();
  }

  @ParameterizedTest
  @DisplayName("should reject single-letter or invalid language codes")
  @ValueSource(strings = {"x", "1", "12", "1234", "xxxx"})
  void shouldRejectInvalidLength(String code) {
    assertThat(validator.isValid(code, null)).isFalse();
  }

  @ParameterizedTest
  @DisplayName("should reject numeric-only codes")
  @ValueSource(strings = {"123", "12-US", "123-456"})
  void shouldRejectNumericLanguage(String code) {
    assertThat(validator.isValid(code, null)).isFalse();
  }
}
