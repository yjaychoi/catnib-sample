package com.catnib.poc.platform.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Validates query search-target tokens.
 *
 * <p>Accepted values:
 *
 * <ul>
 *   <li>{@code SOURCE_SEG} (case-insensitive)
 *   <li>BCP 47 language tags accepted by {@link Bcp47LanguageCode}
 * </ul>
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = SearchTargetTokenValidator.class)
@Documented
public @interface SearchTargetToken {

  /** Default error message. */
  String message() default "Search target must be SOURCE_SEG or a valid BCP 47 language code";

  /** Validation groups. */
  Class<?>[] groups() default {};

  /** Payload for extensibility. */
  Class<? extends Payload>[] payload() default {};
}
