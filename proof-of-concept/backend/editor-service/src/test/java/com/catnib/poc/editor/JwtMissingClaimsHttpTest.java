package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.security.AuthErrorCodes;
import com.catnib.poc.platform.security.AuthErrorMessages;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import com.catnib.poc.platform.test.TestJwtSecurityConfig;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.reactive.server.WebTestClient;

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(JwtMissingClaimsHttpTest.MissingClaimsJwtDecoderConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class JwtMissingClaimsHttpTest extends AbstractEditorPostgresTest {

  @LocalServerPort private int port;

  private WebTestClient webTestClient;

  @BeforeEach
  void setUp() {
    this.webTestClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .defaultHeader(HttpHeaders.AUTHORIZATION, TestJwtSecurityConfig.authorizationHeader())
            .build();
  }

  @Test
  void returns401WithAuthMissingClaimsCode() {
    webTestClient
        .get()
        .uri("/api/projects")
        .exchange()
        .expectStatus()
        .isUnauthorized()
        .expectHeader()
        .contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
        .expectBody()
        .jsonPath("$.code")
        .value(code -> assertThat(code).isEqualTo(AuthErrorCodes.AUTH_MISSING_CLAIMS))
        .jsonPath("$.message")
        .value(
            message ->
                assertThat(message).isEqualTo(AuthErrorMessages.JWT_MISSING_REQUIRED_CLAIMS));
  }

  @TestConfiguration
  static class MissingClaimsJwtDecoderConfig {

    @Bean
    @Primary
    public JwtDecoder testJwtDecoder() {
      return token -> {
        OAuth2Error error =
            new OAuth2Error(
                AuthErrorCodes.AUTH_MISSING_CLAIMS,
                "JWT missing required claims: tenant_id, user_id",
                null);
        throw new JwtValidationException("JWT missing required claims", List.of(error));
      };
    }
  }
}
