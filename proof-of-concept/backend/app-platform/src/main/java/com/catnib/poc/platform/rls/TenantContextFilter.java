package com.catnib.poc.platform.rls;

import com.catnib.poc.platform.security.PrincipalIdsExtractor;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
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
 * <p><b>Registration:</b> Add to {@code JwtSecurityConfig} and desktop runtime security config via:
 *
 * <pre>{@code
 * http.addFilterAfter(new TenantContextFilter(), AnonymousAuthenticationFilter.class)
 * }</pre>
 *
 * @see TenantContext
 * @see com.catnib.poc.platform.security.JwtSecurityConfig
 * @see com.catnib.poc.desktop.security.DesktopSecurityConfig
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
        UUID tenantId = PrincipalIdsExtractor.tenantId(auth);
        if (tenantId == null) {
          throw new IllegalStateException(
              "Authenticated but missing tenant_id. JWT must include tenant_id claim; "
                  + "DesktopAuthentication must provide tenantId.");
        }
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
}
