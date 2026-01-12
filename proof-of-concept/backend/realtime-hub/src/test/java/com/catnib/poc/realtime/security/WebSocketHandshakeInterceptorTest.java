package com.catnib.poc.realtime.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;

/**
 * Unit tests for WebSocketHandshakeInterceptor.
 *
 * <p>Tests authentication header validation and user/tenant extraction.
 */
class WebSocketHandshakeInterceptorTest {

  private WebSocketHandshakeInterceptor interceptor;
  private ServerHttpRequest request;
  private ServerHttpResponse response;
  private WebSocketHandler wsHandler;
  private Map<String, Object> attributes;
  private HttpHeaders headers;

  @BeforeEach
  void setUp() {
    interceptor = new WebSocketHandshakeInterceptor();
    request = mock(ServerHttpRequest.class);
    response = mock(ServerHttpResponse.class);
    wsHandler = mock(WebSocketHandler.class);
    attributes = new HashMap<>();
    headers = new HttpHeaders();
    when(request.getHeaders()).thenReturn(headers);
  }

  @Nested
  class BeforeHandshake {

    @Test
    void allowsRequestWithBearerToken() {
      headers.add("Authorization", "Bearer valid-jwt-token");

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes).containsKey("userId");
      assertThat(attributes).containsKey("tenantId");
    }

    @Test
    void allowsRequestWithDesktopAuthHeader() {
      headers.add("X-Catnib-Desktop-Auth", "shared-secret");

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isTrue();
      assertThat(attributes).containsKey("userId");
      assertThat(attributes).containsKey("tenantId");
    }

    @Test
    void rejectsRequestWithoutAuth() {
      // No headers

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isFalse();
      assertThat(attributes).isEmpty();
    }

    @Test
    void rejectsRequestWithInvalidBearerFormat() {
      headers.add("Authorization", "Basic invalid-format");

      boolean result = interceptor.beforeHandshake(request, response, wsHandler, attributes);

      assertThat(result).isFalse();
    }

    @Test
    void storesDefaultUserIdAndTenantId() {
      headers.add("Authorization", "Bearer token");

      interceptor.beforeHandshake(request, response, wsHandler, attributes);

      String userId = (String) attributes.get("userId");
      String tenantId = (String) attributes.get("tenantId");

      // Default IDs from TenantIds.DEFAULT_TENANT and UserIds.DEFAULT_USER
      assertThat(userId).isNotNull();
      assertThat(tenantId).isNotNull();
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
}
