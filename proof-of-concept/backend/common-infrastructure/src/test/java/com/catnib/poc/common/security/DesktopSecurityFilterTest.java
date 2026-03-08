package com.catnib.poc.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

class DesktopSecurityFilterTest {

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void strictModeRejectsProtectedRequestWhenSecretNotNegotiated()
      throws ServletException, IOException {
    DesktopSecurityFilter filter = new DesktopSecurityFilter(DesktopAuthMode.STRICT);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/projects");
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, new MockFilterChain());

    assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
  }

  @Test
  void strictModeAllowsMatchingSecretAndClearsSecurityContext()
      throws ServletException, IOException {
    DesktopSecurityFilter filter = new DesktopSecurityFilter(DesktopAuthMode.STRICT);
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
    DesktopSecurityFilter filter = new DesktopSecurityFilter(DesktopAuthMode.PERMISSIVE);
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
    DesktopSecurityFilter filter = new DesktopSecurityFilter(DesktopAuthMode.STRICT);
    filter.setExpectedSecret("secret-123");

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/projects");
    request.addHeader("X-Catnib-Desktop-Auth", "wrong-secret");
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, new MockFilterChain());

    assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
  }

  @Test
  void strictModeAllowsActuatorHealthWithoutNegotiatedSecret()
      throws ServletException, IOException {
    DesktopSecurityFilter filter = new DesktopSecurityFilter(DesktopAuthMode.STRICT);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, new MockFilterChain());

    assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_OK);
  }
}
