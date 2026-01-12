package com.catnib.poc.realtime.config;

import com.catnib.poc.realtime.security.AuthorizationChannelInterceptor;
import com.catnib.poc.realtime.security.WebSocketHandshakeInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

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

  public WebSocketConfig(
      WebSocketHandshakeInterceptor handshakeInterceptor,
      AuthorizationChannelInterceptor authzInterceptor) {
    this.handshakeInterceptor = handshakeInterceptor;
    this.authzInterceptor = authzInterceptor;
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
    registry
        .addEndpoint("/ws")
        .addInterceptors(handshakeInterceptor)
        .setAllowedOriginPatterns("*"); // TODO(auth): Restrict origins in production
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    // Intercept STOMP messages for authorization
    registration.interceptors(authzInterceptor);
  }
}
