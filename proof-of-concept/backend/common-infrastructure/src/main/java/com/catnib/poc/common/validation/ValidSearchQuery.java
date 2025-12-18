package com.catnib.poc.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Validates that if the search mode is REGEX, the search pattern is a valid regular expression.
 *
 * <p>This constraint must be applied to the class/record containing the `search` and `mode` fields.
 * It expects the validated object to have implicit or explicit accessors for `search()` (String)
 * and `mode()` (SearchMode).
 */
@Target({ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = SearchQueryValidator.class)
@Documented
public @interface ValidSearchQuery {

  String message() default "Invalid search query for the selected mode";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
