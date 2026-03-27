package com.catnib.poc.desktop.security;

import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.security.AuthErrorResponseWriter;
import com.catnib.poc.platform.security.DesktopAuthMode;
import com.catnib.poc.platform.security.DesktopAuthentication;
import com.catnib.poc.platform.security.DesktopRequestAuthState;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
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
 *   <li>Electron generates a cryptographically random 32-byte secret encoded as 64 lowercase hex
 *   <li>Electron writes "SECRET:{secret}" to JVM stdin
 *   <li>JVM validates and stores the secret, then writes "READY" to stdout only after strict auth
 *       is armed
 *   <li>All HTTP requests must include X-Catnib-Desktop-Auth header with the secret
 * </ol>
 *
 * <p>Strict mode is the runtime default. Local browser/Electron development can opt into {@link
 * DesktopAuthMode#PERMISSIVE} explicitly when stdin negotiation is not part of the flow.
 */
@Component
@Conditional(DesktopCondition.class)
public class DesktopSecurityFilter extends OncePerRequestFilter implements DesktopRequestAuthState {

  private static final String AUTH_HEADER = "X-Catnib-Desktop-Auth";
  private static final Pattern SECRET_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

  private final DesktopAuthMode authMode;
  private final AuthErrorResponseWriter authErrorResponseWriter;
  private volatile @Nullable String expectedSecret;

  public DesktopSecurityFilter(
      @Value("${catnib.desktop.auth.mode:STRICT}") DesktopAuthMode authMode,
      @Value("${catnib.desktop.auth.expected-secret:#{null}}") @Nullable String configuredSecret,
      AuthErrorResponseWriter authErrorResponseWriter) {
    this.authMode = authMode;
    this.authErrorResponseWriter = authErrorResponseWriter;
    this.expectedSecret = normalizeConfiguredSecret(configuredSecret);
  }

  /** Set the expected secret for header validation after successful startup negotiation. */
  public void setExpectedSecret(String secret) {
    this.expectedSecret = secret;
  }

  @Override
  public @Nullable String getExpectedSecret() {
    return this.expectedSecret;
  }

  /** Returns true when desktop requests may proceed while no secret has been negotiated. */
  @Override
  public boolean isPermissiveMode() {
    return authMode == DesktopAuthMode.PERMISSIVE;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    // Allow health checks without auth
    String uri = request.getRequestURI();
    if (isPublicUnauthenticatedPath(uri)) {
      chain.doFilter(request, response);
      return;
    }

    String configuredSecret = expectedSecret;
    if (configuredSecret == null) {
      if (!isPermissiveMode()) {
        authErrorResponseWriter.writeInvalidTokenError(response);
        return;
      }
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
      authErrorResponseWriter.writeInvalidTokenError(response);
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

  private boolean isPublicUnauthenticatedPath(String uri) {
    return uri.equals("/actuator/health")
        || uri.equals("/actuator/info")
        || uri.startsWith("/v3/api-docs")
        || uri.startsWith("/swagger-ui")
        || uri.equals("/swagger-ui.html");
  }

  private static @Nullable String normalizeConfiguredSecret(@Nullable String configuredSecret) {
    if (configuredSecret == null || configuredSecret.isBlank()) {
      return null;
    }
    if (!SECRET_PATTERN.matcher(configuredSecret).matches()) {
      throw new IllegalArgumentException(
          "catnib.desktop.auth.expected-secret must be exactly 64 lowercase hex characters");
    }
    return configuredSecret;
  }
}
