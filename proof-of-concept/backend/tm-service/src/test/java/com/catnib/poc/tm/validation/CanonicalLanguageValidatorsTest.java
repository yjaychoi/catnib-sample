package com.catnib.poc.tm.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.validation.Bcp47LanguageCode;
import com.catnib.poc.tm.dto.tu.CreateTranslationUnitsCommand.VariantInput;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CanonicalLanguageValidatorsTest {

  private Validator validator;

  @BeforeEach
  void setUp() {
    validator = Validation.buildDefaultValidatorFactory().getValidator();
  }

  @Test
  void uniqueCanonicalLanguageTags_rejectsCanonicalDuplicates() {
    TargetLanguages value = new TargetLanguages(Set.of("ko-KR", "ko-kr"));

    Set<ConstraintViolation<TargetLanguages>> violations = validator.validate(value);

    assertThat(violations).hasSize(1);
  }

  @Test
  void uniqueCanonicalVariantTargetLanguages_rejectsCanonicalDuplicates() {
    VariantLanguages value =
        new VariantLanguages(
            Set.of(new VariantInput("ja-JP", "one"), new VariantInput("JA-jp", "two")));

    Set<ConstraintViolation<VariantLanguages>> violations = validator.validate(value);

    assertThat(violations).hasSize(1);
  }

  private record TargetLanguages(
      @UniqueCanonicalLanguageTags Set<@Bcp47LanguageCode String> targetLangs) {}

  private record VariantLanguages(
      @UniqueCanonicalVariantTargetLanguages Set<@Valid VariantInput> variants) {}
}
