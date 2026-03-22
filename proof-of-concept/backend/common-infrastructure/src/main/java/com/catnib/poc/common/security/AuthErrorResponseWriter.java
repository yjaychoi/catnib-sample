package com.catnib.poc.common.security;

import com.catnib.poc.common.web.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.stereotype.Component;

/**
 * Writes consistent JSON error responses for authentication and authorization failures.
 *
 * <p>Maps OAuth2/JWT validation errors into standard {@link ErrorResponse} payloads with
 * application-specific error codes.
 */
@Component
public final class AuthErrorResponseWriter {

  private static final Logger log = LoggerFactory.getLogger(AuthErrorResponseWriter.class);

  private final ObjectMapper objectMapper;

  public AuthErrorResponseWriter(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public void writeAuthenticationError(HttpServletResponse response, AuthenticationException ex)
      throws IOException {
    AuthErrorDetails details = resolveAuthenticationError(ex);
    write(response, HttpStatus.UNAUTHORIZED, ErrorResponse.of(details.code(), details.message()));
  }

  public void writeAuthenticationError(HttpServletResponse response, String code, String message)
      throws IOException {
    write(response, HttpStatus.UNAUTHORIZED, ErrorResponse.of(code, message));
  }

  public void writeInvalidTokenError(HttpServletResponse response) throws IOException {
    writeAuthenticationError(
        response,
        AuthErrorCodes.AUTH_INVALID_TOKEN,
        AuthErrorMessages.INVALID_AUTHENTICATION_TOKEN);
  }

  public void writeAccessDeniedError(HttpServletResponse response, AccessDeniedException ex)
      throws IOException {
    write(
        response,
        HttpStatus.FORBIDDEN,
        ErrorResponse.of(AuthErrorCodes.AUTH_FORBIDDEN, AuthErrorMessages.FORBIDDEN));
  }

  private void write(HttpServletResponse response, HttpStatus status, ErrorResponse error)
      throws IOException {
    if (response.isCommitted()) {
      return;
    }

    response.setStatus(status.value());
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    objectMapper.writeValue(response.getOutputStream(), error);
  }

  private AuthErrorDetails resolveAuthenticationError(AuthenticationException ex) {
    OAuth2Error error = extractOAuth2Error(ex);
    if (error == null) {
      log.debug("Authentication failure without OAuth2Error; returning sanitized response", ex);
      return new AuthErrorDetails(
          AuthErrorCodes.AUTH_INVALID_TOKEN, AuthErrorMessages.INVALID_AUTHENTICATION_TOKEN);
    }

    String errorCode = error.getErrorCode();
    String description = error.getDescription();

    if (AuthErrorCodes.AUTH_MISSING_CLAIMS.equals(errorCode)) {
      log.debug("Authentication failure due to missing required claims: {}", description, ex);
      return new AuthErrorDetails(
          AuthErrorCodes.AUTH_MISSING_CLAIMS, AuthErrorMessages.JWT_MISSING_REQUIRED_CLAIMS);
    }

    log.debug(
        "Authentication failure mapped to sanitized invalid-token response: code={}, description={}",
        errorCode,
        description,
        ex);
    return new AuthErrorDetails(
        AuthErrorCodes.AUTH_INVALID_TOKEN, AuthErrorMessages.INVALID_AUTHENTICATION_TOKEN);
  }

  private @Nullable OAuth2Error extractOAuth2Error(AuthenticationException ex) {
    Throwable cause = ex.getCause();
    if (cause instanceof JwtValidationException validationEx) {
      Collection<OAuth2Error> errors = validationEx.getErrors();
      if (!errors.isEmpty()) {
        return errors.iterator().next();
      }
    }

    if (ex instanceof OAuth2AuthenticationException oauth2Ex) {
      return oauth2Ex.getError();
    }

    if (cause instanceof OAuth2AuthenticationException oauth2Cause) {
      return oauth2Cause.getError();
    }

    return null;
  }

  private record AuthErrorDetails(String code, String message) {}
}
