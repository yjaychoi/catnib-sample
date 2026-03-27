package com.catnib.poc.platform.test;

import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * JWT-only test configuration for SaaS integration tests.
 *
 * <p>This shared fixture intentionally provides only a mock {@link JwtDecoder}. It must not publish
 * ambient {@code EventBus} or authz-client doubles. Tests that need those seams should declare them
 * class-locally via {@code @MockitoBean} or a nested {@code @TestConfiguration}.
 *
 * <p>The mock decoder accepts any token string and returns a Jwt with the default tenant/user
 * claims required by the production security, multi-tenancy, and auditing paths.
 */
@TestConfiguration
public class TestJwtSecurityConfig {

  /**
   * Test token accepted by the mock JwtDecoder.
   *
   * <p>Use this token with a {@code Bearer } prefix in HTTP integration tests.
   */
  public static final String TEST_TOKEN = "test-token";

  private static final String TEST_TENANT_ID = "00000000-0000-0000-0000-000000000002";
  private static final String TEST_USER_ID = "00000000-0000-0000-0000-000000000002";

  /**
   * Returns the Authorization header value for HTTP tests.
   *
   * @return {@code Bearer test-token}
   */
  public static String authorizationHeader() {
    return "Bearer " + TEST_TOKEN;
  }

  @Bean
  @Primary
  JwtDecoder testJwtDecoder() {
    return token ->
        Jwt.withTokenValue(token)
            .header("alg", "none")
            .claim("sub", TEST_USER_ID)
            .claim("user_id", TEST_USER_ID)
            .claim("tenant_id", TEST_TENANT_ID)
            .claim("scope", "read write")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(3600))
            .build();
  }
}
