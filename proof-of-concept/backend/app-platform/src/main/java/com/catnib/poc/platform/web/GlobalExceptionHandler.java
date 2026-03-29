package com.catnib.poc.platform.web;

import com.catnib.poc.platform.security.AuthErrorCodes;
import com.catnib.poc.platform.security.AuthErrorMessages;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Global exception handler for REST controllers.
 *
 * <p>Provides consistent error response format across all API endpoints.
 */
@ControllerAdvice
public class GlobalExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
  private static final String GENERIC_INTERNAL_ERROR_MESSAGE = "An unexpected error occurred";

  /** Handles validation errors from @Valid annotated request bodies. */
  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ErrorResponse> handleValidationErrors(MethodArgumentNotValidException ex) {
    return validationResponse(ex.getBindingResult().getFieldErrors().stream());
  }

  /**
   * Handles query/model binding validation failures for {@code @ParameterObject} request models.
   */
  @ExceptionHandler(BindException.class)
  public ResponseEntity<ErrorResponse> handleBindException(BindException ex) {
    return validationResponse(ex.getBindingResult().getFieldErrors().stream());
  }

  /** Handles method-level validation failures. */
  @ExceptionHandler(HandlerMethodValidationException.class)
  public ResponseEntity<ErrorResponse> handleHandlerMethodValidationException(
      HandlerMethodValidationException ex) {
    Map<String, String> fieldErrors = new LinkedHashMap<>();
    ex.getParameterValidationResults()
        .forEach(
            result -> {
              String field =
                  result.getMethodParameter().getParameterName() != null
                      ? result.getMethodParameter().getParameterName()
                      : "request";
              String message =
                  result.getResolvableErrors().stream()
                      .map(error -> error.getDefaultMessage())
                      .filter(msg -> msg != null && !msg.isBlank())
                      .findFirst()
                      .orElse("Invalid value");
              fieldErrors.putIfAbsent(field, message);
            });

    if (fieldErrors.isEmpty()) {
      fieldErrors.put("request", "Request validation failed");
    }
    ErrorResponse response =
        ErrorResponse.withFieldErrors("VALIDATION_ERROR", "Request validation failed", fieldErrors);
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
  }

  /** Handles type mismatch failures (for example invalid enum query parameter values). */
  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<ErrorResponse> handleMethodArgumentTypeMismatch(
      MethodArgumentTypeMismatchException ex) {
    ErrorResponse response =
        ErrorResponse.withFieldErrors(
            "VALIDATION_ERROR", "Request validation failed", Map.of(ex.getName(), "Invalid value"));
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
  }

  /** Handles generic runtime exceptions. */
  @ExceptionHandler(RuntimeException.class)
  public ResponseEntity<ErrorResponse> handleRuntimeException(RuntimeException ex) {
    RestPublicError publicError = RestPublicErrorSupport.findAnnotation(ex);
    if (publicError != null) {
      return ResponseEntity.status(publicError.status())
          .body(RestPublicErrorSupport.toErrorResponse(ex));
    }

    ErrorResponse response = ErrorResponse.of("INTERNAL_ERROR", GENERIC_INTERNAL_ERROR_MESSAGE);
    log.error("Unhandled runtime exception", ex);
    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
  }

  /** Handles access denied errors thrown from application-layer authorization checks. */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex) {
    ErrorResponse response =
        ErrorResponse.of(AuthErrorCodes.AUTH_FORBIDDEN, AuthErrorMessages.FORBIDDEN);
    return ResponseEntity.status(HttpStatus.FORBIDDEN).body(response);
  }

  private ResponseEntity<ErrorResponse> validationResponse(
      java.util.stream.Stream<org.springframework.validation.FieldError> fieldErrors) {
    Map<String, String> errorMap =
        fieldErrors.collect(
            Collectors.toMap(
                error -> error.getField(),
                this::validationMessage,
                (first, second) -> first,
                LinkedHashMap::new));

    ErrorResponse response =
        ErrorResponse.withFieldErrors("VALIDATION_ERROR", "Request validation failed", errorMap);
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
  }

  private String validationMessage(org.springframework.validation.FieldError error) {
    if (error.isBindingFailure()) {
      return "Invalid value";
    }
    return error.getDefaultMessage() != null ? error.getDefaultMessage() : "Invalid value";
  }
}
