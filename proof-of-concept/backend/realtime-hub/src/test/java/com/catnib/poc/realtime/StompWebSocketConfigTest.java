package com.catnib.poc.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.platform.ratelimit.DistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.RateLimitDecision;
import com.catnib.poc.platform.security.DesktopSecurityFilter;
import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.infrastructure.session.TrackingWebSocketHandlerDecoratorFactory;
import com.catnib.poc.realtime.infrastructure.session.WebSocketSessionHandleRegistry;
import com.catnib.poc.realtime.infrastructure.websocket.AuthorizationChannelInterceptor;
import com.catnib.poc.realtime.infrastructure.websocket.WebSocketConfig;
import com.catnib.poc.realtime.security.RealtimeRouteRegistry;
import com.catnib.poc.realtime.security.WebSocketHandshakeInterceptor;
import com.catnib.poc.realtime.usecase.CheckResourceAccess;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.StompWebSocketEndpointRegistration;

/** Unit tests for realtime-hub WebSocket components. */
@SuppressWarnings("NullAway.Init")
class StompWebSocketConfigTest {

  @Test
  void webSocketHandshakeInterceptorInstantiates() {
    DistributedRateLimiter rateLimiter = mock(DistributedRateLimiter.class);
    when(rateLimiter.tryConsume(any(), anyInt())).thenReturn(RateLimitDecision.allow(100));
    WebSocketHandshakeInterceptor interceptor =
        new WebSocketHandshakeInterceptor(
            (DesktopSecurityFilter) null, (JwtDecoder) null, rateLimiter, false, "catnib_auth");
    assertThat(interceptor).isNotNull();
  }

  @Test
  void authorizationChannelInterceptorInstantiates() {
    CheckResourceAccess mockUseCase = mock(CheckResourceAccess.class);
    WebSocketConnectionRegistry connectionRegistry = mock(WebSocketConnectionRegistry.class);
    WebSocketSessionHandleRegistry sessionRegistry = mock(WebSocketSessionHandleRegistry.class);
    DistributedRateLimiter rateLimiter = mock(DistributedRateLimiter.class);
    AuthorizationChannelInterceptor interceptor =
        new AuthorizationChannelInterceptor(
            mockUseCase,
            connectionRegistry,
            sessionRegistry,
            rateLimiter,
            new RealtimeRouteRegistry(),
            (JwtDecoder) null);
    assertThat(interceptor).isNotNull();
  }

  @Test
  void webSocketConfigUsesConfiguredOriginAllowlist() {
    WebSocketHandshakeInterceptor handshakeInterceptor = mock(WebSocketHandshakeInterceptor.class);
    AuthorizationChannelInterceptor authzInterceptor = mock(AuthorizationChannelInterceptor.class);
    TrackingWebSocketHandlerDecoratorFactory decoratorFactory =
        new TrackingWebSocketHandlerDecoratorFactory(mock(WebSocketSessionHandleRegistry.class));
    WebSocketConfig config =
        new WebSocketConfig(
            handshakeInterceptor,
            authzInterceptor,
            decoratorFactory,
            false,
            new String[] {"http://localhost:5173", "https://app.example.com"});

    StompEndpointRegistry registry = mock(StompEndpointRegistry.class);
    StompWebSocketEndpointRegistration endpointRegistration =
        mock(StompWebSocketEndpointRegistration.class);
    when(registry.addEndpoint("/ws")).thenReturn(endpointRegistration);
    when(endpointRegistration.addInterceptors(handshakeInterceptor))
        .thenReturn(endpointRegistration);

    config.registerStompEndpoints(registry);

    verify(endpointRegistration)
        .setAllowedOriginPatterns("http://localhost:5173", "https://app.example.com");
  }
}
