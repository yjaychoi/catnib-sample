package com.catnib.poc.platform.validation;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SearchTargetTokenValidatorTest {

  private Validator validator;

  @BeforeEach
  void setUp() {
    validator = Validation.buildDefaultValidatorFactory().getValidator();
  }

  @Test
  void validate_sourceSegAndBcp47Token_passesValidation() {
    SearchQuery query = new SearchQuery(List.of("SOURCE_SEG", "ko-kr"));

    Set<ConstraintViolation<SearchQuery>> violations = validator.validate(query);

    assertThat(violations).isEmpty();
  }

  @Test
  void validate_invalidToken_failsValidation() {
    SearchQuery query = new SearchQuery(List.of("target!"));

    Set<ConstraintViolation<SearchQuery>> violations = validator.validate(query);

    assertThat(violations).hasSize(1);
    assertThat(violations.iterator().next().getMessage()).contains("SOURCE_SEG or a valid BCP 47");
  }

  @Test
  void validate_blankToken_failsValidation() {
    SearchQuery query = new SearchQuery(List.of(" "));

    Set<ConstraintViolation<SearchQuery>> violations = validator.validate(query);

    assertThat(violations).hasSize(1);
  }

  private record SearchQuery(@Nullable List<@SearchTargetToken String> searchTargets) {}
}
