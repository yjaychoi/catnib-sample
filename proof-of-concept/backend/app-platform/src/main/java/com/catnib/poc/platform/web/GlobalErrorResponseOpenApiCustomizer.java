package com.catnib.poc.platform.web;

import com.catnib.poc.platform.exception.InvalidLanguageCodeException;
import com.catnib.poc.platform.exception.InvalidRegexException;
import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.ratelimit.RateLimitErrorCodes;
import com.catnib.poc.platform.security.AuthErrorCodes;
import com.catnib.poc.platform.security.AuthErrorMessages;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.servers.Server;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.stereotype.Component;

/**
 * Adds type-safe error response examples to OpenAPI documentation.
 *
 * <p>This customizer programmatically adds example JSON for common error responses, ensuring that
 * error examples stay in sync with the actual {@link ErrorResponse} structure.
 *
 * <p>It also injects appropriate examples into all 400/404 operation responses that use {@link
 * ErrorResponse} as their schema.
 */
@Component
public class GlobalErrorResponseOpenApiCustomizer implements GlobalOpenApiCustomizer {

  /** Fixed timestamp for reproducible OpenAPI examples. */
  private static final Instant EXAMPLE_TIMESTAMP = Instant.parse("2024-01-15T10:30:00Z");

  /** Example for validation errors (400 Bad Request). */
  public static final ErrorResponse VALIDATION_ERROR_EXAMPLE =
      new ErrorResponse(
          "VALIDATION_ERROR",
          "Request validation failed",
          Map.of("name", "must not be blank"),
          EXAMPLE_TIMESTAMP);

  /** Example for explicit bad request errors (400 Bad Request). */
  public static final ErrorResponse BAD_REQUEST_ERROR_EXAMPLE =
      new ErrorResponse(
          PublicBadRequestException.ERROR_CODE, "Invalid request", null, EXAMPLE_TIMESTAMP);

  /** Example for resource not found errors (404 Not Found). */
  public static final ErrorResponse NOT_FOUND_ERROR_EXAMPLE =
      new ErrorResponse(
          ResourceNotFoundException.ERROR_CODE,
          "TranslationMemory not found: 123e4567-e89b-12d3-a456-426614174000",
          null,
          EXAMPLE_TIMESTAMP);

  /** Example for invalid language code errors (400 Bad Request). */
  public static final ErrorResponse INVALID_LANGUAGE_CODE_ERROR_EXAMPLE =
      new ErrorResponse(
          InvalidLanguageCodeException.ERROR_CODE,
          "Invalid language code 'xyz' for field 'sourceLanguage': not a valid BCP 47 tag",
          null,
          EXAMPLE_TIMESTAMP);

  /** Example for invalid regex pattern errors (400 Bad Request). */
  public static final ErrorResponse INVALID_REGEX_ERROR_EXAMPLE =
      new ErrorResponse(
          InvalidRegexException.ERROR_CODE,
          "Invalid regex pattern in field 'filter': unbalanced parenthesis",
          null,
          EXAMPLE_TIMESTAMP);

  /** Example for unauthorized errors (401 Unauthorized). */
  public static final ErrorResponse UNAUTHORIZED_ERROR_EXAMPLE =
      new ErrorResponse(
          AuthErrorCodes.AUTH_MISSING_CLAIMS,
          AuthErrorMessages.JWT_MISSING_REQUIRED_CLAIMS,
          null,
          EXAMPLE_TIMESTAMP);

  /** Example for forbidden errors (403 Forbidden). */
  public static final ErrorResponse FORBIDDEN_ERROR_EXAMPLE =
      new ErrorResponse(
          AuthErrorCodes.AUTH_FORBIDDEN, AuthErrorMessages.FORBIDDEN, null, EXAMPLE_TIMESTAMP);

  /** Example for rate-limit exceeded errors (429 Too Many Requests). */
  public static final ErrorResponse RATE_LIMIT_EXCEEDED_ERROR_EXAMPLE =
      new ErrorResponse(
          RateLimitErrorCodes.RATE_LIMIT_EXCEEDED,
          "Rate limit exceeded. Please retry later.",
          null,
          EXAMPLE_TIMESTAMP);

  @Override
  public void customise(OpenAPI openApi) {
    // Keep OpenAPI server base URL stable for local Traefik routing where APIs are unprefixed.
    openApi.setServers(List.of(new Server().url("/")));

    // Add reusable response components
    if (openApi.getComponents() == null) {
      openApi.components(new io.swagger.v3.oas.models.Components());
    }

    // Add common error responses as reusable components
    openApi
        .getComponents()
        .addResponses(
            "ValidationError", createErrorResponse("Validation failed", VALIDATION_ERROR_EXAMPLE));
    openApi
        .getComponents()
        .addResponses(
            "BadRequestError", createErrorResponse("Bad request", BAD_REQUEST_ERROR_EXAMPLE));

    openApi
        .getComponents()
        .addResponses(
            "NotFoundError", createErrorResponse("Resource not found", NOT_FOUND_ERROR_EXAMPLE));

    openApi
        .getComponents()
        .addResponses(
            "InvalidLanguageCodeError",
            createErrorResponse("Invalid language code", INVALID_LANGUAGE_CODE_ERROR_EXAMPLE));

    openApi
        .getComponents()
        .addResponses(
            "InvalidRegexError",
            createErrorResponse("Invalid regex pattern", INVALID_REGEX_ERROR_EXAMPLE));

    openApi
        .getComponents()
        .addResponses(
            "UnauthorizedError", createErrorResponse("Unauthorized", UNAUTHORIZED_ERROR_EXAMPLE));

    openApi
        .getComponents()
        .addResponses("ForbiddenError", createErrorResponse("Forbidden", FORBIDDEN_ERROR_EXAMPLE));

    openApi
        .getComponents()
        .addResponses(
            "RateLimitError",
            createErrorResponse("Too many requests", RATE_LIMIT_EXCEEDED_ERROR_EXAMPLE));

    // Inject examples into all operation responses
    if (openApi.getPaths() != null) {
      for (PathItem pathItem : openApi.getPaths().values()) {
        injectExamplesIntoOperations(pathItem);
      }
    }
  }

  private void injectExamplesIntoOperations(PathItem pathItem) {
    injectExamplesIntoOperation(pathItem.getGet());
    injectExamplesIntoOperation(pathItem.getPost());
    injectExamplesIntoOperation(pathItem.getPut());
    injectExamplesIntoOperation(pathItem.getPatch());
    injectExamplesIntoOperation(pathItem.getDelete());
  }

  private void injectExamplesIntoOperation(@Nullable Operation operation) {
    if (operation == null || operation.getResponses() == null) {
      return;
    }

    // Inject 404 example
    ApiResponse response404 = operation.getResponses().get("404");
    if (response404 != null) {
      injectExampleIntoResponse(response404, NOT_FOUND_ERROR_EXAMPLE);
    }

    // Inject 400 example (validation errors)
    ApiResponse response400 = operation.getResponses().get("400");
    if (response400 != null) {
      injectExampleIntoResponse(response400, VALIDATION_ERROR_EXAMPLE);
    }

    // Inject 401 example (unauthorized)
    ApiResponse response401 = operation.getResponses().get("401");
    if (response401 != null) {
      injectExampleIntoResponse(response401, UNAUTHORIZED_ERROR_EXAMPLE);
    }

    // Inject 403 example (forbidden)
    ApiResponse response403 = operation.getResponses().get("403");
    if (response403 != null) {
      injectExampleIntoResponse(response403, FORBIDDEN_ERROR_EXAMPLE);
    }

    // Inject 429 example (rate limit)
    ApiResponse response429 = operation.getResponses().get("429");
    if (response429 != null) {
      injectExampleIntoResponse(response429, RATE_LIMIT_EXCEEDED_ERROR_EXAMPLE);
    }
  }

  private void injectExampleIntoResponse(ApiResponse response, ErrorResponse example) {
    Content content = response.getContent();
    if (content == null) {
      return;
    }

    MediaType mediaType = content.get("application/json");
    if (mediaType != null && mediaType.getExample() == null) {
      mediaType.setExample(example);
    }
  }

  private ApiResponse createErrorResponse(String description, ErrorResponse example) {
    return new ApiResponse()
        .description(description)
        .content(new Content().addMediaType("application/json", new MediaType().example(example)));
  }
}
