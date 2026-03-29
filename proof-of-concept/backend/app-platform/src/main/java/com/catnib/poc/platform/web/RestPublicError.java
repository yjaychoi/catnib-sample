package com.catnib.poc.platform.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.http.HttpStatus;

/** Declares the public HTTP error contract for a custom exception. */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface RestPublicError {

  /** Stable client-visible error code. */
  String code();

  /** HTTP status returned when the annotated exception reaches the REST boundary. */
  HttpStatus status();

  /** Short OpenAPI response description for this public error. */
  String description();

  /** Fallback message used when the exception has no explicit detail message. */
  String defaultMessage();

  /** Example message shown in generated OpenAPI components. */
  String exampleMessage() default "";
}
