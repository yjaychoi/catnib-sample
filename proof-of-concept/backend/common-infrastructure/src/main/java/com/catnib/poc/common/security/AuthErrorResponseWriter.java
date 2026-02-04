package com.catnib.poc.common.security;

import com.catnib.poc.common.web.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.jwt.JwtValidationException;

/**
 * Writes consistent JSON error responses for authentication and authorization failures.
 *
 * <p>Maps OAuth2/JWT validation errors into standard {@link ErrorResponse} payloads with
 * application-specific error codes.
 */
public final class AuthErrorResponseWriter {

  private static final String DEFAULT_INVALID_TOKEN_MESSAGE = "Invalid authentication token";
  private static final String DEFAULT_FORBIDDEN_MESSAGE = "Forbidden";
  private static final String DEFAULT_MISSING_CLAIMS_MESSAGE =
      "JWT missing required claims (tenant_id, user_id)";

  private final ObjectMapper objectMapper;

  public AuthErrorResponseWriter(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public void writeAuthenticationError(HttpServletResponse response, AuthenticationException ex)
      throws IOException {
    AuthErrorDetails details = resolveAuthenticationError(ex);
    write(response, HttpStatus.UNAUTHORIZED, ErrorResponse.of(details.code(), details.message()));
  }

  public void writeAccessDeniedError(HttpServletResponse response, AccessDeniedException ex)
      throws IOException {
    write(
        response,
        HttpStatus.FORBIDDEN,
        ErrorResponse.of(AuthErrorCodes.AUTH_FORBIDDEN, DEFAULT_FORBIDDEN_MESSAGE));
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
      return new AuthErrorDetails(AuthErrorCodes.AUTH_INVALID_TOKEN, DEFAULT_INVALID_TOKEN_MESSAGE);
    }

    String errorCode = error.getErrorCode();
    String description = error.getDescription();

    if (AuthErrorCodes.AUTH_MISSING_CLAIMS.equals(errorCode)) {
      return new AuthErrorDetails(
          AuthErrorCodes.AUTH_MISSING_CLAIMS,
          description != null ? description : DEFAULT_MISSING_CLAIMS_MESSAGE);
    }

    if (AuthErrorCodes.AUTH_INVALID_TOKEN.equals(errorCode)
        || OAuth2ErrorCodes.INVALID_TOKEN.equals(errorCode)) {
      return new AuthErrorDetails(
          AuthErrorCodes.AUTH_INVALID_TOKEN,
          description != null ? description : DEFAULT_INVALID_TOKEN_MESSAGE);
    }

    return new AuthErrorDetails(
        AuthErrorCodes.AUTH_INVALID_TOKEN,
        description != null ? description : DEFAULT_INVALID_TOKEN_MESSAGE);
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
