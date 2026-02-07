package com.catnib.poc.realtime.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.common.ratelimit.DistributedRateLimiter;
import com.catnib.poc.common.ratelimit.RateLimitDecision;
import com.catnib.poc.common.security.DesktopSecurityFilter;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.socket.WebSocketHandler;

/**
 * Unit tests for WebSocketHandshakeInterceptor JWT authentication.
 *
 * <p>Tests JWT validation, claim extraction, and fallback to desktop mode.
 */
@SuppressWarnings("NullAway.Init") // Mockito initializes mock fields
class WebSocketJwtAuthenticationTest {

  private WebSocketHandshakeInterceptor interceptor;
  private JwtDecoder jwtDecoder;
  private DesktopSecurityFilter desktopSecurityFilter;
  private ServerHttpRequest request;
  private ServerHttpResponse response;
  private WebSocketHandler wsHandler;
  private Map<String, Object> attributes;
  private DistributedRateLimiter distributedRateLimiter;

  @BeforeEach
  void setUp() {
    jwtDecoder = mock(JwtDecoder.class);
    desktopSecurityFilter = mock(DesktopSecurityFilter.class);
    request = mock(ServerHttpRequest.class);
    response = mock(ServerHttpResponse.class);
    wsHandler = mock(WebSocketHandler.class);
    attributes = new HashMap<>();
    distributedRateLimiter = mock(DistributedRateLimiter.class);
    when(distributedRateLimiter.tryConsume(any(), eq(1))).thenReturn(RateLimitDecision.allow(100));

    // Create interceptor with mocked dependencies
    interceptor = new WebSocketHandshakeInterceptor();
    injectField("jwtDecoder", jwtDecoder);
    injectField("desktopSecurityFilter", desktopSecurityFilter);
    injectField("distributedRateLimiter", distributedRateLimiter);
  }

  @Nested
  class JwtAuthentication {

    @Test
    void shouldAcceptValidJwtWithTenantAndUserClaims() {
      // Given
      String token = "valid-jwt-token";
      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "HS256")
              .claim("tenant_id", "tenant-123")
              .claim("user_id", "user-456")
              .build();

      HttpHeaders headers = new HttpHeaders();
      headers.set("Authorization", "Bearer " + token);
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isTrue();
      assertThat(attributes).containsEntry("tenantId", "tenant-123");
      assertThat(attributes).containsEntry("userId", "user-456");
    }

    @Test
    void shouldRejectJwtMissingTenantId() {
      // Given
      String token = "incomplete-jwt";
      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "HS256")
              .claim("user_id", "user-456") // Missing tenant_id
              .build();

      HttpHeaders headers = new HttpHeaders();
      headers.set("Authorization", "Bearer " + token);
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isFalse();
      assertThat(attributes).isEmpty();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldRejectJwtMissingUserId() {
      // Given
      String token = "incomplete-jwt";
      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "HS256")
              .claim("tenant_id", "tenant-123") // Missing user_id
              .build();

      HttpHeaders headers = new HttpHeaders();
      headers.set("Authorization", "Bearer " + token);
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isFalse();
      assertThat(attributes).isEmpty();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldRejectInvalidJwtSignature() {
      // Given
      String token = "invalid-signature-jwt";
      HttpHeaders headers = new HttpHeaders();
      headers.set("Authorization", "Bearer " + token);
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token))
          .thenThrow(new org.springframework.security.oauth2.jwt.JwtException("Invalid signature"));

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isFalse();
      assertThat(attributes).isEmpty();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldRejectMalformedJwt() {
      // Given
      String token = "not-a-jwt";
      HttpHeaders headers = new HttpHeaders();
      headers.set("Authorization", "Bearer " + token);
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token))
          .thenThrow(new org.springframework.security.oauth2.jwt.BadJwtException("Malformed JWT"));

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isFalse();
      assertThat(attributes).isEmpty();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldRejectAuthorizationHeaderWithoutBearer() {
      // Given
      HttpHeaders headers = new HttpHeaders();
      headers.set("Authorization", "Basic dXNlcjpwYXNz"); // Not Bearer
      when(request.getHeaders()).thenReturn(headers);
      when(desktopSecurityFilter.getExpectedSecret()).thenReturn("some-secret"); // Not dev mode

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isFalse();
      assertThat(attributes).isEmpty();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldAcceptJwtFromCookie() {
      String token = "cookie-token";
      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "HS256")
              .claim("tenant_id", "cookie-tenant")
              .claim("user_id", "cookie-user")
              .build();

      HttpHeaders headers = new HttpHeaders();
      headers.add(HttpHeaders.COOKIE, "catnib_auth=" + token);
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes).containsEntry("tenantId", "cookie-tenant");
      assertThat(attributes).containsEntry("userId", "cookie-user");
    }
  }

  @Nested
  class DesktopAuthentication {

    @Test
    void shouldAcceptValidDesktopSecret() {
      // Given
      HttpHeaders headers = new HttpHeaders();
      headers.set("X-Catnib-Desktop-Auth", "secret-123");
      when(request.getHeaders()).thenReturn(headers);
      when(desktopSecurityFilter.getExpectedSecret()).thenReturn("secret-123");

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isTrue();
      assertThat(attributes).containsKey("tenantId");
      assertThat(attributes).containsKey("userId");
    }

    @Test
    void shouldRejectInvalidDesktopSecret() {
      // Given
      HttpHeaders headers = new HttpHeaders();
      headers.set("X-Catnib-Desktop-Auth", "wrong-secret");
      when(request.getHeaders()).thenReturn(headers);
      when(desktopSecurityFilter.getExpectedSecret()).thenReturn("correct-secret");

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isFalse();
      assertThat(attributes).isEmpty();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldAcceptDesktopDevModeWithoutSecret() {
      // Given
      HttpHeaders headers = new HttpHeaders();
      when(request.getHeaders()).thenReturn(headers); // No auth headers
      when(desktopSecurityFilter.getExpectedSecret()).thenReturn(null); // Dev mode

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isTrue();
      assertThat(attributes).containsKey("tenantId");
      assertThat(attributes).containsKey("userId");
    }

    @Test
    void shouldAcceptAnySecretInDesktopDevMode() {
      // Given
      HttpHeaders headers = new HttpHeaders();
      headers.set("X-Catnib-Desktop-Auth", "any-value");
      when(request.getHeaders()).thenReturn(headers);
      when(desktopSecurityFilter.getExpectedSecret()).thenReturn(null); // Dev mode

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isTrue();
      assertThat(attributes).containsKey("tenantId");
      assertThat(attributes).containsKey("userId");
    }
  }

  @Nested
  class NoAuthentication {

    @Test
    void shouldRejectRequestWithNoAuthHeaders() {
      // Given
      HttpHeaders headers = new HttpHeaders();
      when(request.getHeaders()).thenReturn(headers); // No headers
      when(desktopSecurityFilter.getExpectedSecret()).thenReturn("some-secret"); // Not dev mode

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isFalse();
      assertThat(attributes).isEmpty();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldAllowHandshakeWhenJwtConfiguredAndNoDesktopFilter() {
      HttpHeaders headers = new HttpHeaders();
      when(request.getHeaders()).thenReturn(headers);
      injectField("desktopSecurityFilter", null);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes).containsEntry(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR, true);
    }
  }

  @Nested
  class JwtPriority {

    @Test
    void shouldPreferJwtOverDesktopAuth() {
      // Given - both JWT and desktop auth present
      String token = "valid-jwt-token";
      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "HS256")
              .claim("tenant_id", "jwt-tenant")
              .claim("user_id", "jwt-user")
              .build();

      HttpHeaders headers = new HttpHeaders();
      headers.set("Authorization", "Bearer " + token);
      headers.set("X-Catnib-Desktop-Auth", "desktop-secret");
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token)).thenReturn(jwt);
      when(desktopSecurityFilter.getExpectedSecret()).thenReturn("desktop-secret");

      // When
      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      // Then
      assertThat(result).isTrue();
      // Should use JWT claims, not desktop defaults
      assertThat(attributes).containsEntry("tenantId", "jwt-tenant");
      assertThat(attributes).containsEntry("userId", "jwt-user");
    }
  }

  private void injectField(String name, @Nullable Object value) {
    try {
      var field = WebSocketHandshakeInterceptor.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(interceptor, value);
    } catch (Exception e) {
      throw new RuntimeException("Failed to inject mocks", e);
    }
  }
}
