package com.catnib.poc.platform.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/** Validator for {@link SearchTargetToken}. */
public class SearchTargetTokenValidator implements ConstraintValidator<SearchTargetToken, String> {

  private static final String SOURCE_SEG = "SOURCE_SEG";
  private static final Bcp47LanguageCodeValidator LANGUAGE_CODE_VALIDATOR =
      new Bcp47LanguageCodeValidator();

  @Override
  public boolean isValid(@Nullable String value, @Nullable ConstraintValidatorContext context) {
    if (value == null || value.isBlank()) {
      return false;
    }

    if (SOURCE_SEG.equalsIgnoreCase(value)) {
      return true;
    }

    // Reuse shared language-tag validator for all non-SOURCE target tokens.
    return LANGUAGE_CODE_VALIDATOR.isValid(value.toLowerCase(Locale.ROOT), context);
  }
}
