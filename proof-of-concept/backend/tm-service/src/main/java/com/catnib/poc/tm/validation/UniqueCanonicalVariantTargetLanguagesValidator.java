package com.catnib.poc.tm.validation;

import com.catnib.poc.tm.language.LanguageTagCanonicalizer;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Validator for {@link UniqueCanonicalVariantTargetLanguages}. */
public class UniqueCanonicalVariantTargetLanguagesValidator
    implements ConstraintValidator<
        UniqueCanonicalVariantTargetLanguages, Collection<? extends VariantTargetLanguageCarrier>> {

  @Override
  public boolean isValid(
      @Nullable Collection<? extends VariantTargetLanguageCarrier> variants,
      ConstraintValidatorContext context) {
    if (variants == null) {
      return true;
    }

    Set<String> seen = new HashSet<>();
    for (VariantTargetLanguageCarrier variant : variants) {
      if (variant == null || variant.targetLang() == null || variant.targetLang().isBlank()) {
        // Let nested @NotBlank handle null/blank targetLang.
        continue;
      }
      String canonical;
      try {
        canonical = LanguageTagCanonicalizer.canonicalize(variant.targetLang());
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
