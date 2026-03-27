package com.catnib.poc.platform.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Validates that a collection's size does not exceed a maximum value.
 *
 * <p>Use to prevent bulk operations from overwhelming the system with excessively large payloads.
 *
 * <p>Example usage:
 *
 * <pre>{@code
 * @MaxCollectionSize(200)
 * List<@Valid TranslationUnitInput> units;
 * }</pre>
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = MaxCollectionSizeValidator.class)
@Documented
public @interface MaxCollectionSize {

  /** Maximum allowed collection size. */
  int value();

  /** Default error message. */
  String message() default "Collection size exceeds maximum allowed ({value})";

  /** Validation groups. */
  Class<?>[] groups() default {};

  /** Payload for extensibility. */
  Class<? extends Payload>[] payload() default {};
}
