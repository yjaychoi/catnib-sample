package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.security.AuthErrorCodes;
import com.catnib.poc.platform.security.AuthErrorMessages;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.test.TestJwtSecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class BearerOnlyRestAuthIntegrationTest extends AbstractEditorPostgresTest {

  @LocalServerPort private int port;

  private WebTestClient webTestClient;

  @BeforeEach
  void setUp() {
    webTestClient = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
  }

  @Test
  void bearerHeaderAuthenticatesProtectedRestEndpoint() {
    webTestClient
        .get()
        .uri("/api/projects")
        .header(HttpHeaders.AUTHORIZATION, TestJwtSecurityConfig.authorizationHeader())
        .exchange()
        .expectStatus()
        .isOk();
  }

  @Test
  void cookieOnlyRequestDoesNotAuthenticateProtectedRestEndpoint() {
    webTestClient
        .get()
        .uri("/api/projects")
        .cookie("catnib_auth", TestJwtSecurityConfig.TEST_TOKEN)
        .exchange()
        .expectStatus()
        .isUnauthorized()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
        .expectBody()
        .jsonPath("$.code")
        .value(code -> assertThat(code).isEqualTo(AuthErrorCodes.AUTH_INVALID_TOKEN))
        .jsonPath("$.message")
        .value(
            message ->
                assertThat(message).isEqualTo(AuthErrorMessages.INVALID_AUTHENTICATION_TOKEN));
  }
}
