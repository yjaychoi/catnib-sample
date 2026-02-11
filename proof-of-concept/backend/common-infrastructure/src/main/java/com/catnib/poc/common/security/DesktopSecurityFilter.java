package com.catnib.poc.common.security;

import com.catnib.poc.common.DesktopCondition;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Security filter for desktop mode that validates the shared secret header.
 *
 * <p>The secret is negotiated at startup via stdio with the Electron wrapper:
 *
 * <ol>
 *   <li>Electron generates a cryptographically random secret
 *   <li>Electron writes "SECRET:{secret}" to JVM stdin
 *   <li>JVM stores secret and writes "READY" to stdout
 *   <li>All HTTP requests must include X-Catnib-Desktop-Auth header with the secret
 * </ol>
 *
 * <p>TODO(auth): The stdin negotiation is deferred until Electron integration. Currently this
 * filter accepts any request when no secret has been negotiated.
 */
@Component
@Conditional(DesktopCondition.class)
public class DesktopSecurityFilter extends OncePerRequestFilter {

  private static final String AUTH_HEADER = "X-Catnib-Desktop-Auth";

  // TODO(auth): Enable stdin negotiation when Electron integration is ready
  private volatile @Nullable String expectedSecret;

  /**
   * Set the expected secret for header validation. Called by Electron integration during startup
   * negotiation.
   */
  public void setExpectedSecret(String secret) {
    this.expectedSecret = secret;
  }

  /**
   * Returns the expected secret for validation by other components (e.g., WebSocket interceptor).
   *
   * @return the expected secret, or null if not yet negotiated
   */
  public @Nullable String getExpectedSecret() {
    return this.expectedSecret;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    // Allow health checks without auth
    String uri = request.getRequestURI();
    if (uri.equals("/actuator/health") || uri.equals("/actuator/info")) {
      chain.doFilter(request, response);
      return;
    }

    // If no secret was negotiated, allow the request (development mode)
    // TODO(auth): Remove this fallback once Electron integration is complete
    String configuredSecret = expectedSecret;
    if (configuredSecret == null) {
      setDesktopAuthentication();
      try {
        chain.doFilter(request, response);
      } finally {
        SecurityContextHolder.clearContext();
      }
      return;
    }

    // Validate the secret header
    String header = request.getHeader(AUTH_HEADER);
    if (!configuredSecret.equals(header)) {
      response.sendError(401, "Unauthorized: Invalid or missing " + AUTH_HEADER);
      return;
    }

    // Set up security context with desktop authentication
    setDesktopAuthentication();
    try {
      chain.doFilter(request, response);
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  private void setDesktopAuthentication() {
    SecurityContext ctx = SecurityContextHolder.createEmptyContext();
    ctx.setAuthentication(new DesktopAuthentication());
    SecurityContextHolder.setContext(ctx);
  }
}
