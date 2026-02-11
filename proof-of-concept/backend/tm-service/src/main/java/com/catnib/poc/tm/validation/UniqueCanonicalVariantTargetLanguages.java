package com.catnib.poc.tm.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Validates that variant target languages are unique after canonicalization. */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = UniqueCanonicalVariantTargetLanguagesValidator.class)
@Documented
public @interface UniqueCanonicalVariantTargetLanguages {

  /** Default error message. */
  String message() default "Duplicate target languages are not allowed in variants";

  /** Validation groups. */
  Class<?>[] groups() default {};

  /** Payload for extensibility. */
  Class<? extends Payload>[] payload() default {};
}
