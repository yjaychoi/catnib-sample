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
 * Unit tests for WebSocketHandshakeInterceptor.
 *
 * <p>Tests authentication header validation and user/tenant extraction.
 */
@SuppressWarnings("NullAway.Init")
class WebSocketHandshakeInterceptorTest {

  private WebSocketHandshakeInterceptor interceptor;
  private ServerHttpRequest request;
  private ServerHttpResponse response;
  private WebSocketHandler wsHandler;
  private Map<String, Object> attributes;
  private HttpHeaders headers;
  private JwtDecoder jwtDecoder;
  private DesktopSecurityFilter desktopSecurityFilter;
  private DistributedRateLimiter distributedRateLimiter;

  @BeforeEach
  void setUp() {
    interceptor = new WebSocketHandshakeInterceptor();
    request = mock(ServerHttpRequest.class);
    response = mock(ServerHttpResponse.class);
    wsHandler = mock(WebSocketHandler.class);
    jwtDecoder = mock(JwtDecoder.class);
    desktopSecurityFilter = mock(DesktopSecurityFilter.class);
    distributedRateLimiter = mock(DistributedRateLimiter.class);
    attributes = new HashMap<>();
    headers = new HttpHeaders();
    when(request.getHeaders()).thenReturn(headers);
    when(distributedRateLimiter.tryConsume(any(), eq(1))).thenReturn(RateLimitDecision.allow(100));

    injectField("jwtDecoder", jwtDecoder);
    injectField("desktopSecurityFilter", desktopSecurityFilter);
    injectField("distributedRateLimiter", distributedRateLimiter);
  }

  @Nested
  class BeforeHandshake {

    @Test
    void allowsRequestWithBearerToken() {
      String token = "valid-jwt-token";
      headers.add("Authorization", "Bearer " + token);

      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "none")
              .claim("tenant_id", "tenant-123")
              .claim("user_id", "user-456")
              .build();
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes).containsEntry("userId", "user-456");
      assertThat(attributes).containsEntry("tenantId", "tenant-123");
    }

    @Test
    void allowsRequestWithJwtCookie() {
      String token = "cookie-jwt-token";
      headers.add(HttpHeaders.COOKIE, "catnib_auth=" + token);

      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "none")
              .claim("tenant_id", "tenant-cookie")
              .claim("user_id", "user-cookie")
              .build();
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes).containsEntry("userId", "user-cookie");
      assertThat(attributes).containsEntry("tenantId", "tenant-cookie");
    }

    @Test
    void allowsRequestWithDesktopAuthHeader() {
      headers.add("X-Catnib-Desktop-Auth", "shared-secret");
      when(desktopSecurityFilter.getExpectedSecret()).thenReturn("shared-secret");

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes).containsKey("userId");
      assertThat(attributes).containsKey("tenantId");
    }

    @Test
    void rejectsRequestWithoutAuth() {
      // No headers
      when(desktopSecurityFilter.getExpectedSecret()).thenReturn("some-secret"); // Enforce auth

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isFalse();
      assertThat(attributes).isEmpty();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void allowsHandshakeWithoutTokenWhenJwtConfigured() {
      // No headers, SaaS mode (no desktop filter)
      injectField("desktopSecurityFilter", null);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes).containsEntry(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR, true);
    }

    @Test
    void rejectsRequestWithInvalidBearerFormat() {
      headers.add("Authorization", "Basic invalid-format");
      when(desktopSecurityFilter.getExpectedSecret()).thenReturn("some-secret"); // Enforce auth

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isFalse();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void storesUserIdAndTenantIdFromJwt() {
      String token = "token";
      headers.add("Authorization", "Bearer " + token);

      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "none")
              .claim("tenant_id", "t-1")
              .claim("user_id", "u-1")
              .build();
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      interceptor.beforeHandshake(request, response, wsHandler, attributes);

      String userId = (String) attributes.get("userId");
      String tenantId = (String) attributes.get("tenantId");

      assertThat(userId).isEqualTo("u-1");
      assertThat(tenantId).isEqualTo("t-1");
    }
  }

  @Nested
  class AfterHandshake {

    @Test
    void completesWithoutError() {
      // afterHandshake is a no-op, just verify it doesn't throw
      interceptor.afterHandshake(request, response, wsHandler, null);
      interceptor.afterHandshake(request, response, wsHandler, new RuntimeException("test"));
    }
  }

  private void injectField(String name, @Nullable Object value) {
    try {
      var field = WebSocketHandshakeInterceptor.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(interceptor, value);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }
}
