package com.catnib.poc.platform.test;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Shared assertions for public, unprivileged OpenAPI and Swagger contract checks. */
public final class OpenApiPublicContractAssertions {

  private OpenApiPublicContractAssertions() {
    // Utility class
  }

  public static void assertPublicAndUnprivilegedContract(
      WebTestClient webTestClient,
      OpenApiRequestContextProbe requestContextProbe,
      String forwardedPrefix) {
    assertOpenApiSpecAccessible(webTestClient, requestContextProbe);
    assertSwaggerUiAccessible(webTestClient);
    assertSwaggerInitializerHonorsForwardedPrefix(webTestClient, forwardedPrefix);
    assertOpenApiServersRemainUnprefixed(webTestClient, forwardedPrefix);
  }

  public static void assertNoDataSources(ApplicationContext applicationContext) {
    assertThat(applicationContext.getBeansOfType(DataSource.class)).isEmpty();
  }

  private static void assertOpenApiSpecAccessible(
      WebTestClient webTestClient, OpenApiRequestContextProbe requestContextProbe) {
    requestContextProbe.reset();
    webTestClient
        .get()
        .uri("/v3/api-docs")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String.class)
        .value(body -> assertThat(body).contains("openapi"));
    assertObservedUnprivileged(requestContextProbe, "/v3/api-docs");
  }

  private static void assertSwaggerUiAccessible(WebTestClient webTestClient) {
    webTestClient.get().uri("/swagger-ui.html").exchange().expectStatus().is3xxRedirection();
  }

  private static void assertSwaggerInitializerHonorsForwardedPrefix(
      WebTestClient webTestClient, String forwardedPrefix) {
    webTestClient
        .get()
        .uri("/swagger-ui/swagger-initializer.js")
        .header("X-Forwarded-Prefix", forwardedPrefix)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody(String.class)
        .value(
            body ->
                assertThat(body)
                    .contains(
                        "\"configUrl\" : \"" + forwardedPrefix + "/v3/api-docs/swagger-config\""));
  }

  private static void assertOpenApiServersRemainUnprefixed(
      WebTestClient webTestClient, String forwardedPrefix) {
    webTestClient
        .get()
        .uri("/v3/api-docs")
        .header("X-Forwarded-Prefix", forwardedPrefix)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.servers[0].url")
        .isEqualTo("/");
  }

  private static void assertObservedUnprivileged(
      OpenApiRequestContextProbe requestContextProbe, String expectedRequestPath) {
    OpenApiRequestContextProbe.Observation observation = requestContextProbe.latestObservation();
    assertThat(observation.requestPath()).isEqualTo(expectedRequestPath);
    assertThat(observation.authenticatedPrincipalPresent()).isFalse();
    assertThat(observation.tenantContextPresent()).isFalse();
  }
}
