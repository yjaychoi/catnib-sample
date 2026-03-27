package com.catnib.poc.platform.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Validates BCP 47 language tags in language-region format only.
 *
 * <p>Accepts:
 *
 * <ul>
 *   <li>Language: 2-3 letters (ISO 639) or 5-8 letters (registered)
 *   <li>Region: 2-letter country (ISO 3166-1) or 3-digit area (UN M.49)
 * </ul>
 *
 * <p>Rejects script subtags, variant subtags, and extensions.
 */
public class Bcp47LanguageCodeValidator implements ConstraintValidator<Bcp47LanguageCode, String> {

  // Language: 2-3 letters (ISO 639-1/2/3/5) or 5-8 letters (registered via BCP 47)
  // Region (optional): 2-letter country (ISO 3166-1 alpha-2) or 3-digit area (UN M.49)
  private static final Pattern LANG_REGION =
      Pattern.compile("^([a-zA-Z]{2,3}|[a-zA-Z]{5,8})(-([a-zA-Z]{2}|[0-9]{3}))?$");

  @Override
  public boolean isValid(@Nullable String value, @Nullable ConstraintValidatorContext ctx) {
    if (value == null || value.isBlank()) {
      return true; // Use @NotBlank for null/blank validation
    }

    // Check structure first
    if (!LANG_REGION.matcher(value).matches()) {
      return false;
    }

    // Verify via Locale parsing (ensures language subtag is recognized)
    Locale locale = Locale.forLanguageTag(value);
    return !locale.getLanguage().isEmpty();
  }
}
