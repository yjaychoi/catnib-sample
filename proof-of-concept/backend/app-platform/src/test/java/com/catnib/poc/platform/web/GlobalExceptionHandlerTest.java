package com.catnib.poc.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.pagination.SortDirection;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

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
  void handleInternalRuntimeException_shouldReturnInternalServerError() {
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
  void handleAnnotatedRestPublicExceptions_shouldReturnAnnotatedStatusAndCode() throws Exception {
    for (var entry : RestPublicErrorSupport.findAnnotatedExceptionMetadata().entrySet()) {
      RuntimeException ex = instantiateRuntimeException(entry.getKey(), "Explicit public message");

      ResponseEntity<ErrorResponse> response = handler.handleRuntimeException(ex);

      assertThat(response.getStatusCode()).isEqualTo(entry.getValue().status());
      ErrorResponse body = Objects.requireNonNull(response.getBody());
      assertThat(body.code()).isEqualTo(entry.getValue().code());
      assertThat(body.message()).isEqualTo("Explicit public message");
    }
  }

  @Test
  void handleAnnotatedRestPublicExceptionWithoutMessage_shouldUseAnnotationDefault() {
    RuntimeException ex = new NullMessagePublicBadRequestException();

    ResponseEntity<ErrorResponse> response = handler.handleRuntimeException(ex);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("BAD_REQUEST");
    assertThat(body.message()).isEqualTo("Invalid request");
  }

  @Test
  void handleBindException_shouldReturnValidationError() {
    BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "query");
    bindingResult.addError(new FieldError("query", "searchTargets[0]", "Invalid search target"));
    BindException ex = new BindException(bindingResult);

    ResponseEntity<ErrorResponse> response = handler.handleBindException(ex);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(Objects.requireNonNull(body.fieldErrors()))
        .containsEntry("searchTargets[0]", "Invalid search target");
  }

  @Test
  void handleHandlerMethodValidationException_shouldReturnValidationError() throws Exception {
    HandlerMethodValidationException ex = mock(HandlerMethodValidationException.class);
    ParameterValidationResult result = mock(ParameterValidationResult.class);
    Method method = TestController.class.getDeclaredMethod("endpoint", String.class);
    MethodParameter methodParameter = new MethodParameter(method, 0);
    when(result.getMethodParameter()).thenReturn(methodParameter);
    when(result.getResolvableErrors())
        .thenReturn(
            List.of(new DefaultMessageSourceResolvable(new String[] {"code"}, "Bad token")));
    when(ex.getParameterValidationResults()).thenReturn(List.of(result));

    ResponseEntity<ErrorResponse> response = handler.handleHandlerMethodValidationException(ex);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(Objects.requireNonNull(body.fieldErrors()).values()).contains("Bad token");
  }

  @Test
  void handleMethodArgumentTypeMismatch_shouldReturnValidationError() throws Exception {
    Method method = TestController.class.getDeclaredMethod("sortEndpoint", SortDirection.class);
    MethodParameter parameter = new MethodParameter(method, 0);
    MethodArgumentTypeMismatchException ex =
        new MethodArgumentTypeMismatchException(
            "SIDEWAYS", SortDirection.class, "dir", parameter, new IllegalArgumentException());

    ResponseEntity<ErrorResponse> response = handler.handleMethodArgumentTypeMismatch(ex);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    ErrorResponse body = Objects.requireNonNull(response.getBody());
    assertThat(body.code()).isEqualTo("VALIDATION_ERROR");
    assertThat(Objects.requireNonNull(body.fieldErrors())).containsEntry("dir", "Invalid value");
  }

  private static final class TestController {
    @SuppressWarnings("unused")
    void endpoint(String searchTargets) {}

    @SuppressWarnings("unused")
    void sortEndpoint(SortDirection dir) {}
  }

  private static final class NullMessagePublicBadRequestException
      extends PublicBadRequestException {
    private NullMessagePublicBadRequestException() {
      super("seed");
    }

    @Override
    public @Nullable String getMessage() {
      return null;
    }
  }

  private RuntimeException instantiateRuntimeException(
      Class<? extends Throwable> exceptionType, String message) throws Exception {
    Throwable throwable = exceptionType.getDeclaredConstructor(String.class).newInstance(message);
    assertThat(throwable).isInstanceOf(RuntimeException.class);
    return (RuntimeException) throwable;
  }
}
