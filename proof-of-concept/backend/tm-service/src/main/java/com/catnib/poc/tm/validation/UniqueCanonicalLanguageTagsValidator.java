package com.catnib.poc.tm.validation;

import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Validator for {@link UniqueCanonicalLanguageTags}. */
public class UniqueCanonicalLanguageTagsValidator
    implements ConstraintValidator<UniqueCanonicalLanguageTags, Collection<String>> {

  @Override
  public boolean isValid(
      @Nullable Collection<String> languageTags, ConstraintValidatorContext context) {
    if (languageTags == null) {
      return true;
    }
    Set<String> seen = new HashSet<>();
    for (String languageTag : languageTags) {
      if (languageTag == null || languageTag.isBlank()) {
        // Let @NotBlank handle null/blank values.
        continue;
      }
      String canonical;
      try {
        canonical = LanguageTagCanonicalizer.canonicalize(languageTag);
      } catch (IllegalArgumentException ex) {
        return false;
      }
      if (!seen.add(canonical)) {
        return false;
      }
    }
    return true;
  }
}
