package com.catnib.poc.platform.web;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

/** Shared helpers for the explicit REST-public custom exception contract. */
final class RestPublicErrorSupport {

  private static final String BASE_PACKAGE = "com.catnib.poc";

  private RestPublicErrorSupport() {}

  static @Nullable RestPublicError findAnnotation(Class<?> type) {
    Class<?> current = type;
    while (current != null) {
      RestPublicError annotation = current.getAnnotation(RestPublicError.class);
      if (annotation != null) {
        return annotation;
      }
      current = current.getSuperclass();
    }
    return null;
  }

  static @Nullable RestPublicError findAnnotation(Throwable throwable) {
    return findAnnotation(throwable.getClass());
  }

  static ErrorResponse toErrorResponse(Throwable throwable) {
    RestPublicError annotation =
        Objects.requireNonNull(
            findAnnotation(throwable), "Exception must declare @RestPublicError");
    return ErrorResponse.of(annotation.code(), resolveMessage(throwable, annotation));
  }

  static ErrorResponse exampleErrorResponse(RestPublicError annotation, Instant timestamp) {
    String exampleMessage =
        annotation.exampleMessage().isBlank()
            ? annotation.defaultMessage()
            : annotation.exampleMessage();
    return new ErrorResponse(annotation.code(), exampleMessage, null, timestamp);
  }

  static String responseComponentName(RestPublicError annotation) {
    StringBuilder builder = new StringBuilder();
    for (String segment : annotation.code().toLowerCase(Locale.ROOT).split("_")) {
      if (!segment.isBlank()) {
        builder.append(Character.toUpperCase(segment.charAt(0))).append(segment.substring(1));
      }
    }
    return builder.append("Error").toString();
  }

  static List<Class<? extends Throwable>> findAnnotatedExceptionTypes() {
    ClassPathScanningCandidateComponentProvider scanner =
        new ClassPathScanningCandidateComponentProvider(false);
    scanner.addIncludeFilter(new AnnotationTypeFilter(RestPublicError.class));

    List<Class<? extends Throwable>> exceptionTypes = new ArrayList<>();
    for (BeanDefinition candidate : scanner.findCandidateComponents(BASE_PACKAGE)) {
      String className = candidate.getBeanClassName();
      if (className == null) {
        continue;
      }
      try {
        Class<?> candidateClass = Class.forName(className);
        if (!Throwable.class.isAssignableFrom(candidateClass)) {
          throw new IllegalStateException(
              "@RestPublicError must only annotate Throwable types: " + candidateClass.getName());
        }
        @SuppressWarnings("unchecked")
        Class<? extends Throwable> exceptionType = (Class<? extends Throwable>) candidateClass;
        exceptionTypes.add(exceptionType);
      } catch (ClassNotFoundException e) {
        throw new IllegalStateException("Failed to load @RestPublicError type: " + className, e);
      }
    }
    exceptionTypes.sort(Comparator.comparing(Class::getName));
    return exceptionTypes;
  }

  static Map<Class<? extends Throwable>, RestPublicError> findAnnotatedExceptionMetadata() {
    Map<Class<? extends Throwable>, RestPublicError> metadata = new LinkedHashMap<>();
    for (Class<? extends Throwable> exceptionType : findAnnotatedExceptionTypes()) {
      RestPublicError annotation = findAnnotation(exceptionType);
      if (annotation == null) {
        throw new IllegalStateException(
            "Scanned @RestPublicError type without annotation: " + exceptionType.getName());
      }
      metadata.put(exceptionType, annotation);
    }
    return metadata;
  }

  private static String resolveMessage(Throwable throwable, RestPublicError annotation) {
    String message = throwable.getMessage();
    return message == null || message.isBlank() ? annotation.defaultMessage() : message;
  }
}
