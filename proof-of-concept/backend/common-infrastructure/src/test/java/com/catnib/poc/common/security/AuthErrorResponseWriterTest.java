package com.catnib.poc.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.jwt.JwtValidationException;

class AuthErrorResponseWriterTest {

  private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
  private final AuthErrorResponseWriter writer = new AuthErrorResponseWriter(objectMapper);

  @Test
  void sanitizesInvalidTokenDescriptions() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    OAuth2AuthenticationException exception =
        new OAuth2AuthenticationException(
            new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "framework detail", null));

    writer.writeAuthenticationError(response, exception);

    assertThat(response.getStatus()).isEqualTo(401);
    var body = objectMapper.readTree(response.getContentAsByteArray());
    assertThat(body.get("code").asText()).isEqualTo(AuthErrorCodes.AUTH_INVALID_TOKEN);
    assertThat(body.get("message").asText())
        .isEqualTo(AuthErrorMessages.INVALID_AUTHENTICATION_TOKEN);
    assertThat(response.getContentAsString()).doesNotContain("framework detail");
  }

  @Test
  void preservesStableMissingClaimsContract() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    JwtValidationException exception =
        new JwtValidationException(
            "missing claims",
            List.of(
                new OAuth2Error(
                    AuthErrorCodes.AUTH_MISSING_CLAIMS, "raw missing claims detail", null)));

    writer.writeAuthenticationError(
        response,
        new OAuth2AuthenticationException(
            new OAuth2Error(AuthErrorCodes.AUTH_MISSING_CLAIMS, "unused", null), exception));

    assertThat(response.getStatus()).isEqualTo(401);
    var body = objectMapper.readTree(response.getContentAsByteArray());
    assertThat(body.get("code").asText()).isEqualTo(AuthErrorCodes.AUTH_MISSING_CLAIMS);
    assertThat(body.get("message").asText())
        .isEqualTo(AuthErrorMessages.JWT_MISSING_REQUIRED_CLAIMS);
    assertThat(response.getContentAsString()).doesNotContain("raw missing claims detail");
  }
}
