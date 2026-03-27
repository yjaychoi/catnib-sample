package com.catnib.poc.platform.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Validates that a string is a valid BCP 47 language tag in language-region format.
 *
 * <p>Accepted formats:
 *
 * <ul>
 *   <li>Language only: {@code en}, {@code zh}, {@code sgn} (2-3 letters) or registered (5-8
 *       letters)
 *   <li>Language + region: {@code en-US}, {@code zh-CN}, {@code es-419} (2-letter country or
 *       3-digit area)
 * </ul>
 *
 * <p>Script and variant subtags are NOT allowed. Use with {@code @NotBlank} for null/blank
 * validation.
 *
 * @see <a href="https://tools.ietf.org/html/bcp47">BCP 47</a>
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = Bcp47LanguageCodeValidator.class)
@Documented
public @interface Bcp47LanguageCode {

  /** Default error message. */
  String message() default "Invalid language code (expected format: 'en' or 'en-US')";

  /** Validation groups. */
  Class<?>[] groups() default {};

  /** Payload for extensibility. */
  Class<? extends Payload>[] payload() default {};
}
