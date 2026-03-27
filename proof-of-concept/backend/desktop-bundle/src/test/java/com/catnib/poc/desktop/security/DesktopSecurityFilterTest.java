package com.catnib.poc.desktop.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.security.AuthErrorCodes;
import com.catnib.poc.platform.security.AuthErrorMessages;
import com.catnib.poc.platform.security.AuthErrorResponseWriter;
import com.catnib.poc.platform.security.DesktopAuthMode;
import com.catnib.poc.platform.security.DesktopAuthentication;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class DesktopSecurityFilterTest {

  private final ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void strictModeRejectsProtectedRequestWhenSecretNotNegotiated()
      throws ServletException, IOException {
    DesktopSecurityFilter filter = createFilter(DesktopAuthMode.STRICT);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/projects");
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, new MockFilterChain());

    assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
    var body = objectMapper.readTree(response.getContentAsByteArray());
    assertThat(body.path("code").stringValue()).isEqualTo(AuthErrorCodes.AUTH_INVALID_TOKEN);
    assertThat(body.path("message").stringValue())
        .isEqualTo(AuthErrorMessages.INVALID_AUTHENTICATION_TOKEN);
  }

  @Test
  void strictModeAllowsMatchingSecretAndClearsSecurityContext()
      throws ServletException, IOException {
    DesktopSecurityFilter filter = createFilter(DesktopAuthMode.STRICT);
    filter.setExpectedSecret("secret-123");

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/projects");
    request.addHeader("X-Catnib-Desktop-Auth", "secret-123");
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicReference<Authentication> observedAuthentication = new AtomicReference<>();
    FilterChain chain =
        new FilterChain() {
          @Override
          public void doFilter(ServletRequest request, ServletResponse response) {
            observedAuthentication.set(
                Objects.requireNonNull(SecurityContextHolder.getContext().getAuthentication()));
          }
        };

    filter.doFilter(request, response, chain);

    assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_OK);
    assertThat(observedAuthentication.get()).isInstanceOf(DesktopAuthentication.class);
    assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
  }

  @Test
  void permissiveModeAllowsProtectedRequestWithoutNegotiatedSecret()
      throws ServletException, IOException {
    DesktopSecurityFilter filter = createFilter(DesktopAuthMode.PERMISSIVE);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/projects");
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicReference<Authentication> observedAuthentication = new AtomicReference<>();
    FilterChain chain =
        new FilterChain() {
          @Override
          public void doFilter(ServletRequest request, ServletResponse response) {
            observedAuthentication.set(
                Objects.requireNonNull(SecurityContextHolder.getContext().getAuthentication()));
          }
        };

    filter.doFilter(request, response, chain);

    assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_OK);
    assertThat(observedAuthentication.get()).isInstanceOf(DesktopAuthentication.class);
  }

  @Test
  void strictModeRejectsInvalidSecret() throws ServletException, IOException {
    DesktopSecurityFilter filter = createFilter(DesktopAuthMode.STRICT);
    filter.setExpectedSecret("secret-123");

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/projects");
    request.addHeader("X-Catnib-Desktop-Auth", "wrong-secret");
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, new MockFilterChain());

    assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
    var body = objectMapper.readTree(response.getContentAsByteArray());
    assertThat(body.path("code").stringValue()).isEqualTo(AuthErrorCodes.AUTH_INVALID_TOKEN);
    assertThat(body.path("message").stringValue())
        .isEqualTo(AuthErrorMessages.INVALID_AUTHENTICATION_TOKEN);
  }

  @Test
  void strictModeAllowsActuatorHealthWithoutNegotiatedSecret()
      throws ServletException, IOException {
    DesktopSecurityFilter filter = createFilter(DesktopAuthMode.STRICT);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, new MockFilterChain());

    assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_OK);
  }

  @Test
  void strictModeAllowsOpenApiWithoutNegotiatedSecret() throws ServletException, IOException {
    DesktopSecurityFilter filter = createFilter(DesktopAuthMode.STRICT);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v3/api-docs");
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, new MockFilterChain());

    assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_OK);
  }

  @Test
  void constructorAcceptsConfiguredStrictLocalDevSecret() {
    DesktopSecurityFilter filter =
        createFilter(
            DesktopAuthMode.STRICT,
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");

    assertThat(filter.getExpectedSecret())
        .isEqualTo("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");
  }

  @Test
  void constructorRejectsInvalidConfiguredStrictLocalDevSecret() {
    assertThatThrownBy(() -> createFilter(DesktopAuthMode.STRICT, "dev-mode"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("catnib.desktop.auth.expected-secret");
  }

  private DesktopSecurityFilter createFilter(DesktopAuthMode authMode) {
    return createFilter(authMode, null);
  }

  private DesktopSecurityFilter createFilter(
      DesktopAuthMode authMode, @Nullable String configuredExpectedSecret) {
    return new DesktopSecurityFilter(
        authMode, configuredExpectedSecret, new AuthErrorResponseWriter(objectMapper));
  }
}
