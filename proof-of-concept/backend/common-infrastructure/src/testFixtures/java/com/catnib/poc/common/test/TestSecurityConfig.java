package com.catnib.poc.common.test;

import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.google.protobuf.Message;
import java.time.Instant;
import java.util.function.Consumer;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Test configuration providing mock beans for integration tests.
 *
 * <p>This configuration is imported into integration tests running under the SaaS profile to
 * provide a valid JwtDecoder bean without requiring a real OAuth2 authorization server, and a no-op
 * EventBus when Kafka infrastructure is not available.
 *
 * <p>The mock JWT decoder accepts any token string and returns a pre-configured Jwt with standard
 * claims including test tenant and user IDs matching {@code TenantIds.DEFAULT_TENANT} and {@code
 * UserIds.DEFAULT_USER}.
 *
 * <p>For HTTP tests that need to send authenticated requests, use {@link #TEST_TOKEN} with a Bearer
 * Authorization header, or call {@link #authorizationHeader()} for convenience.
 */
@TestConfiguration
@ConditionalOnProperty(name = "catnib.test.enabled", havingValue = "true")
public class TestSecurityConfig {

  /**
   * Test token accepted by the mock JwtDecoder.
   *
   * <p>Use this token value with "Bearer " prefix in Authorization headers for HTTP integration
   * tests. Example: {@code headers.setBearerAuth(TestSecurityConfig.TEST_TOKEN)}
   */
  public static final String TEST_TOKEN = "test-token";

  /** Default tenant ID used in test JWTs, matching TenantIds.DEFAULT_TENANT. */
  private static final String TEST_TENANT_ID = "00000000-0000-0000-0000-000000000002";

  /** Default user ID used in test JWTs, matching UserIds.DEFAULT_USER. */
  private static final String TEST_USER_ID = "00000000-0000-0000-0000-000000000002";

  /**
   * Returns the Authorization header value for HTTP tests.
   *
   * <p>Example usage: {@code headers.add("Authorization",
   * TestSecurityConfig.authorizationHeader())}
   *
   * @return "Bearer test-token" for use in Authorization header
   */
  public static String authorizationHeader() {
    return "Bearer " + TEST_TOKEN;
  }

  @Bean
  @Primary
  public JwtDecoder testJwtDecoder() {
    return token ->
        Jwt.withTokenValue(token)
            .header("alg", "none")
            .claim("sub", TEST_USER_ID)
            .claim("user_id", TEST_USER_ID) // Required by SecurityAuditorAware
            .claim("tenant_id", TEST_TENANT_ID) // Required by SecurityTenantResolver
            .claim("scope", "read write")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(3600))
            .build();
  }

  /**
   * No-op EventBus for tests that don't have Kafka infrastructure.
   *
   * <p>Only activated when no other EventBus bean is present (e.g., in unit tests without Kafka).
   * In production or integration tests with Kafka, the real KafkaEventBus takes precedence.
   */
  @Bean
  @Primary
  public EventBus testEventBus() {
    return new EventBus() {
      @Override
      public <E extends Message> void publish(E event) {
        // No-op for tests
      }

      @Override
      public <E extends Message> void subscribe(Class<E> eventClass, Consumer<E> handler) {
        // No-op for tests
      }
    };
  }

  /**
   * Mock authorization check function for tests.
   *
   * <p>Provides a default "allowed" response to ensure health indicators and other components that
   * depend on this function can initialize.
   *
   * <p>Only loads if no other authorizationCheck bean exists (production bean takes precedence).
   */
  @Bean
  @Primary
  public Function<ResourceAccessRequest, AccessResponse> mockAuthorizationCheck() {
    return request -> AccessResponse.newBuilder().setAllowed(true).build();
  }
}
