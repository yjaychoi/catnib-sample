package com.catnib.poc.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

class GlobalExceptionHandlerTest {

  private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

  @Test
  void handleValidationErrors_shouldReturnBadRequestWithFieldErrors() {
    // Arrange
    MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
    BindingResult bindingResult = mock(BindingResult.class);
    when(ex.getBindingResult()).thenReturn(bindingResult);

    FieldError fieldError = new FieldError("object", "fieldName", "error message");
    when(bindingResult.getFieldErrors()).thenReturn(List.of(fieldError));

    // Act
    ResponseEntity<ErrorResponse> response = handler.handleValidationErrors(ex);

    // Assert
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getBody()).isNotNull();
    var body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(body.fieldErrors()).containsEntry("fieldName", "error message");
  }

  @Test
  void handleRuntimeException_shouldReturnInternalServerError() {
    // Arrange
    RuntimeException ex = new RuntimeException("Something went wrong");

    // Act
    ResponseEntity<ErrorResponse> response = handler.handleRuntimeException(ex);

    // Assert
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(response.getBody()).isNotNull();
    var body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("INTERNAL_ERROR");
    assertThat(body.message()).isEqualTo("An unexpected error occurred");
  }

  @Test
  void handleAccessDenied_shouldReturnForbidden() {
    AccessDeniedException ex = new AccessDeniedException("Denied");

    ResponseEntity<ErrorResponse> response = handler.handleAccessDenied(ex);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(response.getBody()).isNotNull();
    var body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("AUTH_FORBIDDEN");
    assertThat(body.message()).isEqualTo("Forbidden");
  }

  @Test
  void handleIllegalArgument_shouldReturnBadRequest() {
    // Arrange
    IllegalArgumentException ex = new IllegalArgumentException("Invalid argument");

    // Act
    ResponseEntity<ErrorResponse> response = handler.handleIllegalArgument(ex);

    // Assert
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getBody()).isNotNull();
    var body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("BAD_REQUEST");
    assertThat(body.message()).isEqualTo("Invalid argument");
  }

  @Test
  void handleResourceNotFound_shouldReturnNotFound() {
    // Arrange
    var ex = new com.catnib.poc.common.exception.ResourceNotFoundException("Project not found");

    // Act
    ResponseEntity<ErrorResponse> response = handler.handleResourceNotFound(ex);

    // Assert
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(response.getBody()).isNotNull();
    var body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("NOT_FOUND");
    assertThat(body.message()).isEqualTo("Project not found");
  }
}
