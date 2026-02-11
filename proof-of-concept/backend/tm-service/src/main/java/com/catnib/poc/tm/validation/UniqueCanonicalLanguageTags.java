package com.catnib.poc.tm.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Validates that language tags are unique after canonicalization. */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = UniqueCanonicalLanguageTagsValidator.class)
@Documented
public @interface UniqueCanonicalLanguageTags {

  /** Default error message. */
  String message() default "Duplicate language codes are not allowed";

  /** Validation groups. */
  Class<?>[] groups() default {};

  /** Payload for extensibility. */
  Class<? extends Payload>[] payload() default {};
}
