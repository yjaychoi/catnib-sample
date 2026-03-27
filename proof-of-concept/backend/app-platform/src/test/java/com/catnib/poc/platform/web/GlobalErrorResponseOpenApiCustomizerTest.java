package com.catnib.poc.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.ratelimit.RateLimitErrorCodes;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;

/**
 * Ensures that all custom exceptions with ERROR_CODE have corresponding examples in {@link
 * GlobalErrorResponseOpenApiCustomizer}.
 *
 * <p>This test acts as a safeguard to catch forgotten exceptions when adding new ones.
 */
class GlobalErrorResponseOpenApiCustomizerTest {

  private static final String EXCEPTION_PACKAGE = "com.catnib.poc.platform.exception";

  @Test
  void allCustomExceptionsWithErrorCodeHaveOpenApiExamples() throws Exception {
    // Find all ERROR_CODE values from exceptions in the exception package
    Set<String> exceptionErrorCodes = findExceptionErrorCodes();

    // Sanity check: we should have found error codes
    assertThat(exceptionErrorCodes)
        .as(
            "Test setup: should find at least one exception with ERROR_CODE in %s",
            EXCEPTION_PACKAGE)
        .isNotEmpty();

    // Actually run the customizer and get the registered error codes
    Set<String> documentedErrorCodes = findDocumentedErrorCodesFromOpenApi();

    // Verify all exception error codes are documented
    Set<String> missing = new HashSet<>(exceptionErrorCodes);
    missing.removeAll(documentedErrorCodes);

    assertThat(missing)
        .as(
            "All custom exceptions with ERROR_CODE should have examples registered via"
                + " addResponses() in GlobalErrorResponseOpenApiCustomizer")
        .isEmpty();
  }

  /** Scans the exception package for classes that have a public static final ERROR_CODE field. */
  private Set<String> findExceptionErrorCodes() throws Exception {
    Set<String> errorCodes = new HashSet<>();

    // Get all RuntimeException subclasses in the exception package
    Set<Class<?>> classes = findExceptionClassesInPackage(EXCEPTION_PACKAGE);

    for (Class<?> clazz : classes) {
      try {
        Field errorCodeField = clazz.getField("ERROR_CODE");
        if (Modifier.isStatic(errorCodeField.getModifiers())
            && Modifier.isFinal(errorCodeField.getModifiers())
            && errorCodeField.getType() == String.class) {
          String errorCode = (String) errorCodeField.get(null);
          errorCodes.add(errorCode);
        }
      } catch (NoSuchFieldException ignored) {
        // This exception doesn't have an ERROR_CODE field, skip it
      }
    }

    return errorCodes;
  }

  /**
   * Finds all RuntimeException subclasses in the given package using Spring's classpath scanner.
   *
   * <p>This approach works with both filesystem classes (IDE) and JAR-packaged classes (Gradle).
   */
  private Set<Class<?>> findExceptionClassesInPackage(String packageName)
      throws ClassNotFoundException {
    Set<Class<?>> classes = new HashSet<>();

    // Use Spring's classpath scanner - works with both files and JARs
    ClassPathScanningCandidateComponentProvider scanner =
        new ClassPathScanningCandidateComponentProvider(false);
    scanner.addIncludeFilter(new AssignableTypeFilter(RuntimeException.class));

    for (BeanDefinition bd : scanner.findCandidateComponents(packageName)) {
      String className = bd.getBeanClassName();
      if (className != null) {
        classes.add(Class.forName(className));
      }
    }

    return classes;
  }

  /** Runs the customizer and extracts error codes from actually registered responses. */
  private Set<String> findDocumentedErrorCodesFromOpenApi() {
    Set<String> errorCodes = new HashSet<>();

    // Create a fresh OpenAPI object and run the customizer
    OpenAPI openApi = new OpenAPI();
    GlobalErrorResponseOpenApiCustomizer customizer = new GlobalErrorResponseOpenApiCustomizer();
    customizer.customise(openApi);

    // Extract error codes from registered responses
    if (openApi.getComponents() != null && openApi.getComponents().getResponses() != null) {
      Map<String, ApiResponse> responses = openApi.getComponents().getResponses();

      for (ApiResponse response : responses.values()) {
        if (response.getContent() != null
            && response.getContent().get("application/json") != null) {
          Object example = response.getContent().get("application/json").getExample();
          if (example instanceof ErrorResponse errorResponse) {
            errorCodes.add(errorResponse.code());
          }
        }
      }
    }

    return errorCodes;
  }

  @Test
  void registersRateLimitComponentAndInjects429Example() {
    OpenAPI openApi = new OpenAPI();
    PathItem pathItem = new PathItem();
    Operation operation = new Operation();
    operation.setResponses(
        new ApiResponses()
            .addApiResponse(
                "429",
                new ApiResponse()
                    .description("Too many requests")
                    .content(new Content().addMediaType("application/json", new MediaType()))));
    pathItem.setGet(operation);
    openApi.setPaths(new Paths().addPathItem("/api/projects", pathItem));

    new GlobalErrorResponseOpenApiCustomizer().customise(openApi);

    ApiResponse component =
        Objects.requireNonNull(openApi.getComponents()).getResponses().get("RateLimitError");
    Content componentContent = Objects.requireNonNull(component).getContent();
    MediaType componentMediaType = Objects.requireNonNull(componentContent).get("application/json");
    ErrorResponse componentExample =
        (ErrorResponse) Objects.requireNonNull(componentMediaType).getExample();
    assertThat(componentExample.code()).isEqualTo(RateLimitErrorCodes.RATE_LIMIT_EXCEEDED);

    PathItem customizedPath = Objects.requireNonNull(openApi.getPaths()).get("/api/projects");
    Operation customizedOperation = Objects.requireNonNull(customizedPath).getGet();
    ApiResponse response429 = Objects.requireNonNull(customizedOperation).getResponses().get("429");
    Content responseContent = Objects.requireNonNull(response429).getContent();
    MediaType responseMediaType = Objects.requireNonNull(responseContent).get("application/json");
    ErrorResponse operationExample =
        (ErrorResponse) Objects.requireNonNull(responseMediaType).getExample();
    assertThat(operationExample.code()).isEqualTo(RateLimitErrorCodes.RATE_LIMIT_EXCEEDED);
  }
}
