package com.catnib.poc.platform.test;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.rls.TenantContext;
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
    // Run before TransactionalTestExecutionListener (4000)
    // ensuring TenantContext is set before transaction starts/connection acquired
    return 3500;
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
        new JwtAuthenticationToken(
            jwt, List.of(new SimpleGrantedAuthority(Authorities.SCOPE_READ)));

    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(authToken);
    SecurityContextHolder.setContext(context);
    TenantContext.set(TenantIds.DEFAULT_TENANT);
  }

  @Override
  public void afterTestMethod(TestContext testContext) {
    // Only clear if we set it
    if (!isSpringBootTest(testContext)) {
      return;
    }
    SecurityContextHolder.clearContext();
    TenantContext.clear();
  }

  private boolean isSpringBootTest(TestContext testContext) {
    return org.springframework.test.context.TestContextAnnotationUtils.hasAnnotation(
        testContext.getTestClass(), SpringBootTest.class);
  }
}
