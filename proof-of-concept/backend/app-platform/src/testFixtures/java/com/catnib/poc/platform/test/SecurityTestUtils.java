package com.catnib.poc.platform.test;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.security.DesktopAuthentication;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Test utilities for setting up security context in tests.
 *
 * <p>Use these methods instead of relying on production fallbacks. All production code requires
 * proper authentication - tests must set up security context explicitly.
 *
 * <h2>Usage</h2>
 *
 * <pre>{@code
 * @BeforeEach
 * void setUp() {
 *     SecurityTestUtils.setTenant(MY_TENANT_ID);
 * }
 *
 * @AfterEach
 * void tearDown() {
 *     SecurityTestUtils.clearContext();
 * }
 * }</pre>
 */
public final class SecurityTestUtils {

  private SecurityTestUtils() {
    // Utility class
  }

  /**
   * Sets up security context with the given tenant and default user IDs.
   *
   * @param tenantId the tenant ID for this test
   */
  public static void setTenant(UUID tenantId) {
    setTenant(tenantId, UserIds.DEFAULT_USER);
  }

  /**
   * Sets up security context with the given tenant and user IDs.
   *
   * @param tenantId the tenant ID for this test
   * @param userId the user ID for this test
   */
  public static void setTenant(UUID tenantId, UUID userId) {
    Jwt jwt =
        Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .subject(userId.toString())
            .claim("tenant_id", tenantId.toString())
            .claim("user_id", userId.toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(3600))
            .build();

    // Create token with SCOPE_read authority to ensure it's marked as authenticated
    JwtAuthenticationToken authToken =
        new JwtAuthenticationToken(
            jwt,
            java.util.List.of(
                new org.springframework.security.core.authority.SimpleGrantedAuthority(
                    Authorities.SCOPE_READ)));

    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(authToken);
    SecurityContextHolder.setContext(context);
    TenantContext.set(tenantId);
  }

  /**
   * Sets up security context with default tenant and user IDs.
   *
   * <p>Use this for simple tests that don't care about specific tenant/user values.
   */
  public static void setDefaultTenant() {
    setTenant(TenantIds.DEFAULT_TENANT, UserIds.DEFAULT_USER);
  }

  /**
   * Sets up security context with desktop authentication.
   *
   * <p>Use this for desktop-specific tests.
   */
  public static void setDesktopAuth() {
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(new DesktopAuthentication());
    SecurityContextHolder.setContext(context);
  }

  /** Clears the security context. Call in @AfterEach to avoid test pollution. */
  public static void clearContext() {
    SecurityContextHolder.clearContext();
    TenantContext.clear();
  }

  /**
   * Creates HTTP headers with bearer auth token for use in integration tests.
   *
   * @return HttpHeaders with Content-Type JSON and Bearer Auth set to TEST_TOKEN
   */
  public static org.springframework.http.HttpHeaders createAuthHeaders() {
    org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
    headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
    headers.setBearerAuth(TestJwtSecurityConfig.TEST_TOKEN);
    return headers;
  }
}
