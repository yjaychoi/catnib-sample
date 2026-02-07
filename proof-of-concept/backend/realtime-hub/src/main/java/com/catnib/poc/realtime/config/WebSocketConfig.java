package com.catnib.poc.realtime.config;

import com.catnib.poc.realtime.infrastructure.session.TrackingWebSocketHandlerDecoratorFactory;
import com.catnib.poc.realtime.security.AuthorizationChannelInterceptor;
import com.catnib.poc.realtime.security.WebSocketHandshakeInterceptor;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

/**
 * WebSocket configuration with STOMP messaging.
 *
 * <p>Configures:
 *
 * <ul>
 *   <li>/ws endpoint for STOMP connections
 *   <li>/topic destinations for real-time event broadcasts
 *   <li>Authorization interceptor for subscription validation
 * </ul>
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

  private final WebSocketHandshakeInterceptor handshakeInterceptor;
  private final AuthorizationChannelInterceptor authzInterceptor;
  private final TrackingWebSocketHandlerDecoratorFactory sessionTrackingDecoratorFactory;
  private final boolean allowAllOrigins;
  private final List<String> allowedOriginPatterns;

  public WebSocketConfig(
      WebSocketHandshakeInterceptor handshakeInterceptor,
      AuthorizationChannelInterceptor authzInterceptor,
      TrackingWebSocketHandlerDecoratorFactory sessionTrackingDecoratorFactory,
      @Value("${catnib.websocket.allow-all-origins:false}") boolean allowAllOrigins,
      @Value(
              "${catnib.websocket.allowed-origin-patterns:http://localhost:5173,http://127.0.0.1:5173}")
          String[] allowedOriginPatterns) {
    this.handshakeInterceptor = handshakeInterceptor;
    this.authzInterceptor = authzInterceptor;
    this.sessionTrackingDecoratorFactory = sessionTrackingDecoratorFactory;
    this.allowAllOrigins = allowAllOrigins;
    this.allowedOriginPatterns =
        List.of(allowedOriginPatterns).stream()
            .map(String::trim)
            .filter(pattern -> !pattern.isEmpty())
            .toList();
  }

  @Override
  public void configureMessageBroker(MessageBrokerRegistry config) {
    // Enable simple in-memory broker for /topic destinations
    config.enableSimpleBroker("/topic");
    // Client-to-server messages prefix (for future features)
    config.setApplicationDestinationPrefixes("/app");
  }

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) {
    // WebSocket endpoint at /ws
    var endpointRegistration = registry.addEndpoint("/ws").addInterceptors(handshakeInterceptor);
    if (allowAllOrigins) {
      endpointRegistration.setAllowedOriginPatterns("*");
    } else {
      endpointRegistration.setAllowedOriginPatterns(allowedOriginPatterns.toArray(String[]::new));
    }
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    // Intercept STOMP messages for authorization
    registration.interceptors(authzInterceptor);
  }

  @Override
  public void configureWebSocketTransport(WebSocketTransportRegistration registry) {
    registry.addDecoratorFactory(sessionTrackingDecoratorFactory);
  }
}
