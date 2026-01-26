package com.catnib.poc.common.rls;

import com.catnib.poc.common.security.DesktopAuthentication;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Sets TenantContext from authenticated user for EVERY request.
 *
 * <p>Must run AFTER Spring Security authentication but BEFORE any controller/repository code. This
 * ensures TenantContext is available for JdbcTemplate queries that never touch Hibernate.
 *
 * <p><b>CRITICAL:</b> Do NOT annotate with {@code @Component}. Register via {@code
 * SecurityFilterChain.addFilterAfter()} to avoid double execution.
 *
 * <p><b>Registration:</b> Add to {@code JwtSecurityConfig} and {@code DesktopSecurityConfig} via:
 *
 * <pre>{@code
 * http.addFilterAfter(new TenantContextFilter(), AnonymousAuthenticationFilter.class)
 * }</pre>
 *
 * @see TenantContext
 * @see com.catnib.poc.common.security.JwtSecurityConfig
 * @see com.catnib.poc.common.security.DesktopSecurityConfig
 */
public class TenantContextFilter extends OncePerRequestFilter {
  private static final Logger log = LoggerFactory.getLogger(TenantContextFilter.class);

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {

    try {
      Authentication auth = SecurityContextHolder.getContext().getAuthentication();

      // ✅ CRITICAL: Explicitly check for anonymous auth (isAuthenticated() returns true for
      // anonymous!)
      if (auth != null
          && auth.isAuthenticated()
          && !(auth instanceof AnonymousAuthenticationToken)) {
        UUID tenantId = extractTenantId(auth);
        TenantContext.set(tenantId);
        log.trace("Set TenantContext to {} for request {}", tenantId, request.getRequestURI());
      } else {
        log.trace(
            "Skipping TenantContext for anonymous/unauthenticated request: {}",
            request.getRequestURI());
      }

      chain.doFilter(request, response);
    } finally {
      TenantContext.clear();
      log.trace("Cleared TenantContext after request");
    }
  }

  private UUID extractTenantId(Authentication auth) {
    // Desktop mode
    if (auth instanceof DesktopAuthentication desktopAuth) {
      return desktopAuth.getTenantId();
    }

    // JWT/SaaS mode
    if (auth.getPrincipal() instanceof Jwt jwt) {
      @Nullable String tenantId = jwt.getClaimAsString("tenant_id");
      if (tenantId != null) {
        return UUID.fromString(tenantId);
      }
      throw new IllegalStateException("JWT missing required 'tenant_id' claim");
    }

    throw new IllegalStateException(
        "Unsupported authentication type: " + auth.getClass().getName());
  }
}
