package com.catnib.poc.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.jspecify.annotations.Nullable;

/**
 * Validator for {@link ValidRegex}.
 *
 * <p>Checks if the string can be compiled into a {@link Pattern}.
 */
public class ValidRegexValidator implements ConstraintValidator<ValidRegex, String> {

  @Override
  public boolean isValid(@Nullable String value, @Nullable ConstraintValidatorContext ctx) {
    if (value == null || value.isBlank()) {
      return true; // Use @NotBlank if required, this only validates syntax if present
    }

    try {
      Pattern.compile(value);
      return true;
    } catch (PatternSyntaxException e) {
      if (ctx != null) {
        ctx.disableDefaultConstraintViolation();
        ctx.buildConstraintViolationWithTemplate(
                "Invalid regular expression: " + e.getDescription())
            .addConstraintViolation();
      }
      return false;
    }
  }
}
