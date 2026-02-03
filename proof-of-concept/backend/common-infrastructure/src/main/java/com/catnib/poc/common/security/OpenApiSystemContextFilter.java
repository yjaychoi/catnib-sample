package com.catnib.poc.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ensures OpenAPI/Swagger requests run under system context.
 *
 * <p>OpenAPI generation should not touch tenant data, but any accidental DB access must still have
 * a TenantContext after RLS hardening. This filter wraps OpenAPI/Swagger requests with {@link
 * PrincipalContext#withSystemContext}, preventing missing-tenant failures.
 */
public class OpenApiSystemContextFilter extends OncePerRequestFilter {

  private final PrincipalContext principalContext;

  public OpenApiSystemContextFilter(PrincipalContext principalContext) {
    this.principalContext = principalContext;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    if (!isOpenApiRequest(request)) {
      chain.doFilter(request, response);
      return;
    }

    try {
      principalContext.withSystemContext(
          () -> {
            try {
              chain.doFilter(request, response);
            } catch (IOException | ServletException e) {
              throw new OpenApiFilterException(e);
            }
            return null;
          });
    } catch (OpenApiFilterException e) {
      Throwable cause = e.getCause();
      if (cause instanceof IOException io) {
        throw io;
      }
      if (cause instanceof ServletException se) {
        throw se;
      }
      throw e;
    }
  }

  private boolean isOpenApiRequest(HttpServletRequest request) {
    String path = request.getRequestURI();
    if (path == null) {
      return false;
    }
    return path.startsWith("/v3/api-docs")
        || path.startsWith("/swagger-ui")
        || path.equals("/swagger-ui.html");
  }

  private static final class OpenApiFilterException extends RuntimeException {
    private OpenApiFilterException(Throwable cause) {
      super(cause);
    }
  }
}
