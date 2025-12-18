package com.catnib.poc.common.validation;

import com.catnib.poc.common.search.SearchMode;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public class SearchQueryValidator implements ConstraintValidator<ValidSearchQuery, Object> {

  @Override
  public boolean isValid(Object value, ConstraintValidatorContext context) {
    if (value == null) {
      return true;
    }

    boolean valid = true;
    valid = validatePair(value, "search", "searchMode", context) && valid;
    valid = validatePair(value, "filterSearch", "filterSearchMode", context) && valid;
    return valid;
  }

  /** Validates a search/mode pair. Returns true if valid, false if a violation was added. */
  private boolean validatePair(
      Object value, String searchField, String modeField, ConstraintValidatorContext context) {
    try {
      Method searchMethod = value.getClass().getMethod(searchField);
      Method modeMethod = value.getClass().getMethod(modeField);

      String search = (String) searchMethod.invoke(value);
      SearchMode mode = (SearchMode) modeMethod.invoke(value);

      if (search != null && mode == SearchMode.REGEX) {
        try {
          Pattern.compile(search);
        } catch (PatternSyntaxException e) {
          context.disableDefaultConstraintViolation();
          context
              .buildConstraintViolationWithTemplate(
                  "Invalid regular expression: " + e.getDescription())
              .addPropertyNode(searchField)
              .addConstraintViolation();
          return false;
        }
      }
      return true;

    } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
      // If methods don't exist, we skip validation for that pair (considered valid).
      return true;
    }
  }
}
