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
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;

/**
 * Ensures that all annotated REST-public exceptions have corresponding examples in {@link
 * GlobalErrorResponseOpenApiCustomizer}.
 *
 * <p>This test acts as a safeguard to catch forgotten annotation wiring or accidental public
 * exposure of internal exceptions.
 */
class GlobalErrorResponseOpenApiCustomizerTest {

  private static final String INTERNAL_CACHE_EXCEPTION_PACKAGE =
      "com.catnib.poc.platform.cache.exception";
  private static final String INTERNAL_STORAGE_EXCEPTION_PACKAGE =
      "com.catnib.poc.platform.storage.exception";

  @Test
  void allAnnotatedRestPublicExceptionsHaveOpenApiExamples() {
    Set<String> annotatedErrorCodes = findAnnotatedErrorCodes();

    // Sanity check: we should have found error codes
    assertThat(annotatedErrorCodes)
        .as("Test setup: should find at least one exception annotated with @RestPublicError")
        .isNotEmpty();

    // Actually run the customizer and get the registered error codes
    Set<String> documentedErrorCodes = findDocumentedErrorCodesFromOpenApi();

    // Verify all exception error codes are documented
    Set<String> missing = new HashSet<>(annotatedErrorCodes);
    missing.removeAll(documentedErrorCodes);

    assertThat(missing)
        .as(
            "All @RestPublicError exceptions should have examples registered via addResponses()"
                + " in GlobalErrorResponseOpenApiCustomizer")
        .isEmpty();
  }

  @Test
  void unannotatedInternalExceptionsRemainOutOfPublicOpenApiContract() throws Exception {
    Set<Class<?>> documentedPublicExceptions =
        new HashSet<>(RestPublicErrorSupport.findAnnotatedExceptionTypes());

    assertThat(findExceptionClassesInPackage(INTERNAL_CACHE_EXCEPTION_PACKAGE))
        .noneMatch(documentedPublicExceptions::contains);
    assertThat(findExceptionClassesInPackage(INTERNAL_STORAGE_EXCEPTION_PACKAGE))
        .noneMatch(documentedPublicExceptions::contains);
  }

  /** Scans the codebase for classes that declare {@link RestPublicError}. */
  private Set<String> findAnnotatedErrorCodes() {
    Set<String> errorCodes = new HashSet<>();

    for (RestPublicError annotation :
        RestPublicErrorSupport.findAnnotatedExceptionMetadata().values()) {
      errorCodes.add(annotation.code());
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

  @Test
  void legacyErrorCodeFieldsAreGoneFromAnnotatedExceptions() {
    for (Class<? extends Throwable> exceptionType :
        RestPublicErrorSupport.findAnnotatedExceptionTypes()) {
      assertThat(exceptionType.isAnnotationPresent(RestPublicError.class)).isTrue();
      assertThat(findLegacyErrorCodeField(exceptionType)).isNull();
    }
  }

  private @Nullable Field findLegacyErrorCodeField(Class<?> exceptionType) {
    try {
      Field field = exceptionType.getDeclaredField("ERROR_CODE");
      if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
        return field;
      }
      return null;
    } catch (NoSuchFieldException ignored) {
      return null;
    }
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
