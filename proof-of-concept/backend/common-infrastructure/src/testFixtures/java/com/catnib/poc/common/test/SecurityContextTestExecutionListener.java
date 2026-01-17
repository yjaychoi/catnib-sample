package com.catnib.poc.common.test;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.UserIds;
import java.time.Instant;
import java.util.List;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.Ordered;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;

/**
 * TestExecutionListener that automatically sets up security context for Spring Boot integration
 * tests.
 *
 * <p>This eliminates the need for manual SecurityTestUtils.setTenant() calls in every test. The
 * security context is set up before each test method and cleared after.
 *
 * <p>Only applies to tests annotated with @SpringBootTest to avoid interfering with pure unit
 * tests.
 *
 * <p>Uses DEFAULT_TENANT and DEFAULT_USER for consistency with test data seeding.
 */
public class SecurityContextTestExecutionListener implements TestExecutionListener, Ordered {

  @Override
  public int getOrder() {
    // Run after Spring's listeners but before test methods
    return Ordered.LOWEST_PRECEDENCE - 100;
  }

  @Override
  public void beforeTestMethod(TestContext testContext) {
    // Only apply to @SpringBootTest classes
    if (!isSpringBootTest(testContext)) {
      return;
    }

    // Set up default security context for tests
    Jwt jwt =
        Jwt.withTokenValue("test-token")
            .header("alg", "HS256")
            .header("typ", "JWT")
            .claim("tenant_id", TenantIds.DEFAULT_TENANT.toString())
            .claim("user_id", UserIds.DEFAULT_USER.toString())
            .subject(UserIds.DEFAULT_USER.toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(3600))
            .build();

    JwtAuthenticationToken authToken =
        new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("SCOPE_read")));

    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(authToken);
    SecurityContextHolder.setContext(context);
  }

  @Override
  public void afterTestMethod(TestContext testContext) {
    // Only clear if we set it
    if (!isSpringBootTest(testContext)) {
      return;
    }
    SecurityContextHolder.clearContext();
  }

  private boolean isSpringBootTest(TestContext testContext) {
    return org.springframework.test.context.TestContextAnnotationUtils.hasAnnotation(
        testContext.getTestClass(), SpringBootTest.class);
  }
}
