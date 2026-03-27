package com.catnib.poc.realtime.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.ratelimit.DistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.RateLimitDecision;
import com.catnib.poc.platform.ratelimit.RateLimitKey;
import com.catnib.poc.platform.security.DesktopRequestAuthState;
import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.socket.WebSocketHandler;

/** Unit tests for WebSocketHandshakeInterceptor authentication behavior. */
@SuppressWarnings("NullAway.Init")
class WebSocketJwtAuthenticationTest {

  private JwtDecoder jwtDecoder;
  private DesktopRequestAuthState desktopRequestAuthState;
  private ServerHttpRequest request;
  private ServerHttpResponse response;
  private WebSocketHandler wsHandler;
  private Map<String, Object> attributes;
  private DistributedRateLimiter distributedRateLimiter;

  @BeforeEach
  void setUp() {
    jwtDecoder = mock(JwtDecoder.class);
    desktopRequestAuthState = mock(DesktopRequestAuthState.class);
    request = mock(ServerHttpRequest.class);
    response = mock(ServerHttpResponse.class);
    wsHandler = mock(WebSocketHandler.class);
    attributes = new HashMap<>();
    distributedRateLimiter = mock(DistributedRateLimiter.class);
    when(distributedRateLimiter.tryConsume(any(), eq(1))).thenReturn(RateLimitDecision.allow(100));
    when(request.getRemoteAddress()).thenReturn(new InetSocketAddress("10.0.0.20", 8080));
  }

  @Nested
  class JwtAuthentication {

    @Test
    void shouldAcceptValidJwtWithTenantUserAndScopes() {
      WebSocketHandshakeInterceptor interceptor = newJwtOnlyInterceptor(false);

      String token = "valid-jwt-token";
      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "HS256")
              .claim("tenant_id", "tenant-123")
              .claim("user_id", "user-456")
              .claim("scope", "read write")
              .build();

      HttpHeaders headers = new HttpHeaders();
      headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + token);
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes)
          .containsEntry(WebSocketHandshakeInterceptor.TENANT_ID_ATTR, "tenant-123");
      assertThat(attributes).containsEntry(WebSocketHandshakeInterceptor.USER_ID_ATTR, "user-456");
      assertThat(attributes)
          .containsEntry(
              WebSocketHandshakeInterceptor.AUTHORITIES_ATTR,
              List.of(Authorities.SCOPE_READ, Authorities.SCOPE_WRITE));
      assertThat(attributes).doesNotContainKey(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR);
    }

    @Test
    void shouldRejectJwtMissingTenantId() {
      WebSocketHandshakeInterceptor interceptor = newJwtOnlyInterceptor(false);

      String token = "incomplete-jwt";
      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "HS256")
              .claim("user_id", "user-456")
              .claim("scope", "read")
              .build();

      HttpHeaders headers = new HttpHeaders();
      headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + token);
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isFalse();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldRejectJwtMissingScopes() {
      WebSocketHandshakeInterceptor interceptor = newJwtOnlyInterceptor(false);

      String token = "no-scope-jwt";
      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "HS256")
              .claim("tenant_id", "tenant-123")
              .claim("user_id", "user-456")
              .build();

      HttpHeaders headers = new HttpHeaders();
      headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + token);
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isFalse();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldRejectInvalidJwtSignature() {
      WebSocketHandshakeInterceptor interceptor = newJwtOnlyInterceptor(false);

      String token = "invalid-signature-jwt";
      HttpHeaders headers = new HttpHeaders();
      headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + token);
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token)).thenThrow(new BadJwtException("Invalid signature"));

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isFalse();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldAcceptJwtFromCookie() {
      WebSocketHandshakeInterceptor interceptor = newJwtOnlyInterceptor(false);

      String token = "cookie-token";
      Jwt jwt =
          Jwt.withTokenValue(token)
              .header("alg", "HS256")
              .claim("tenant_id", "cookie-tenant")
              .claim("user_id", "cookie-user")
              .claim("scope", "read")
              .build();

      HttpHeaders headers = new HttpHeaders();
      headers.add(HttpHeaders.COOKIE, "catnib_auth=" + token);
      when(request.getHeaders()).thenReturn(headers);
      when(jwtDecoder.decode(token)).thenReturn(jwt);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes)
          .containsEntry(WebSocketHandshakeInterceptor.TENANT_ID_ATTR, "cookie-tenant")
          .containsEntry(WebSocketHandshakeInterceptor.USER_ID_ATTR, "cookie-user")
          .containsEntry(
              WebSocketHandshakeInterceptor.AUTHORITIES_ATTR, List.of(Authorities.SCOPE_READ));
    }
  }

  @Nested
  class DesktopAuthentication {

    @Test
    void shouldAcceptValidDesktopSecret() {
      WebSocketHandshakeInterceptor interceptor =
          new WebSocketHandshakeInterceptor(
              desktopRequestAuthState, null, distributedRateLimiter, false, "catnib_auth");

      HttpHeaders headers = new HttpHeaders();
      headers.set("X-Catnib-Desktop-Auth", "secret-123");
      when(request.getHeaders()).thenReturn(headers);
      when(desktopRequestAuthState.getExpectedSecret()).thenReturn("secret-123");
      when(desktopRequestAuthState.isPermissiveMode()).thenReturn(false);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes).containsKey(WebSocketHandshakeInterceptor.TENANT_ID_ATTR);
      assertThat(attributes).containsKey(WebSocketHandshakeInterceptor.USER_ID_ATTR);
      assertThat(attributes)
          .containsEntry(
              WebSocketHandshakeInterceptor.AUTHORITIES_ATTR,
              List.of(Authorities.SCOPE_READ, Authorities.SCOPE_WRITE, Authorities.SCOPE_ADMIN));
    }

    @Test
    void shouldRejectInvalidDesktopSecret() {
      WebSocketHandshakeInterceptor interceptor =
          new WebSocketHandshakeInterceptor(
              desktopRequestAuthState, null, distributedRateLimiter, false, "catnib_auth");

      HttpHeaders headers = new HttpHeaders();
      headers.set("X-Catnib-Desktop-Auth", "wrong-secret");
      when(request.getHeaders()).thenReturn(headers);
      when(desktopRequestAuthState.getExpectedSecret()).thenReturn("correct-secret");
      when(desktopRequestAuthState.isPermissiveMode()).thenReturn(false);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isFalse();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void shouldRejectDesktopHandshakeWithoutNegotiatedSecretInStrictMode() {
      WebSocketHandshakeInterceptor interceptor =
          new WebSocketHandshakeInterceptor(
              desktopRequestAuthState, null, distributedRateLimiter, false, "catnib_auth");

      HttpHeaders headers = new HttpHeaders();
      when(request.getHeaders()).thenReturn(headers);
      when(desktopRequestAuthState.getExpectedSecret()).thenReturn(null);
      when(desktopRequestAuthState.isPermissiveMode()).thenReturn(false);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isFalse();
      verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    }
  }

  @Nested
  class HandshakeFallback {

    @Test
    void shouldAllowAuthPendingWhenJwtConfiguredAndNoDesktopFilter() {
      WebSocketHandshakeInterceptor interceptor = newJwtOnlyInterceptor(false);

      HttpHeaders headers = new HttpHeaders();
      when(request.getHeaders()).thenReturn(headers);

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes).containsEntry(WebSocketHandshakeInterceptor.AUTH_PENDING_ATTR, true);
    }

    @Test
    void spoofedForwardedForIsIgnoredByDefault() {
      WebSocketHandshakeInterceptor interceptor = newJwtOnlyInterceptor(false);

      HttpHeaders headers = new HttpHeaders();
      headers.set("X-Forwarded-For", "203.0.113.77");
      when(request.getHeaders()).thenReturn(headers);
      when(request.getRemoteAddress()).thenReturn(new InetSocketAddress("10.0.0.42", 8080));

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
      verify(distributedRateLimiter).tryConsume(keyCaptor.capture(), eq(1));
      assertThat(keyCaptor.getValue().fallbackIdentity()).isEqualTo("10.0.0.42");
    }

    @Test
    void trustedForwardedForUsesForwardedIdentityWhenOptedIn() {
      WebSocketHandshakeInterceptor interceptor = newJwtOnlyInterceptor(true);

      HttpHeaders headers = new HttpHeaders();
      headers.set("X-Forwarded-For", "203.0.113.77, 198.51.100.10");
      when(request.getHeaders()).thenReturn(headers);
      when(request.getRemoteAddress()).thenReturn(new InetSocketAddress("10.0.0.42", 8080));

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      ArgumentCaptor<RateLimitKey> keyCaptor = ArgumentCaptor.forClass(RateLimitKey.class);
      verify(distributedRateLimiter).tryConsume(keyCaptor.capture(), eq(1));
      assertThat(keyCaptor.getValue().fallbackIdentity()).isEqualTo("203.0.113.77");
    }
  }

  private WebSocketHandshakeInterceptor newJwtOnlyInterceptor(boolean trustForwardedFor) {
    return new WebSocketHandshakeInterceptor(
        null, jwtDecoder, distributedRateLimiter, trustForwardedFor, "catnib_auth");
  }
}
