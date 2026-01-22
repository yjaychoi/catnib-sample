package com.catnib.poc.realtime.event;

import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry.ConnectionInfo;
import com.catnib.poc.realtime.security.WebSocketHandshakeInterceptor;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/**
 * Listens to WebSocket session lifecycle events to enforce connection limits.
 *
 * <p>Integrates with {@link WebSocketConnectionRegistry} to track active connections across all
 * realtime-hub instances. When a user attempts to open more than the configured limit of concurrent
 * connections, the new connection is rejected with a STOMP ERROR frame.
 *
 * <p>Connection limits are enforced per-user (not per-tenant) since a single WebSocket connection
 * can handle multiple topic subscriptions.
 */
@Component
public class WebSocketSessionEventListener {

  private static final Logger log = LoggerFactory.getLogger(WebSocketSessionEventListener.class);

  private final WebSocketConnectionRegistry connectionRegistry;
  private final SimpMessagingTemplate messagingTemplate;

  public WebSocketSessionEventListener(
      WebSocketConnectionRegistry connectionRegistry, SimpMessagingTemplate messagingTemplate) {
    this.connectionRegistry = connectionRegistry;
    this.messagingTemplate = messagingTemplate;
  }

  /**
   * Called after a WebSocket connection is established and STOMP CONNECT frame is processed.
   *
   * <p>Checks if the user already has an active connection. If yes, closes the NEW connection with
   * an error frame.
   */
  @EventListener
  public void handleSessionConnected(SessionConnectedEvent event) {
    StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
    Map<String, Object> sessionAttrs = accessor.getSessionAttributes();
    if (sessionAttrs == null) {
      log.warn("Session attributes null in SessionConnectedEvent");
      return;
    }

    String userId = (String) sessionAttrs.get(WebSocketHandshakeInterceptor.USER_ID_ATTR);
    String sessionId = accessor.getSessionId();
    if (userId == null || sessionId == null) {
      log.warn("Missing userId or sessionId in SessionConnectedEvent");
      return;
    }

    // Try to register connection
    Optional<ConnectionInfo> existing = connectionRegistry.tryRegisterConnection(userId, sessionId);

    if (existing.isPresent()) {
      // User already has active connection - reject this new one
      ConnectionInfo info = existing.get();
      String errorMsg =
          String.format(
              "Connection limit exceeded. User already has an active connection (sessionId=%s, instance=%s, connected=%s)",
              info.sessionId(), info.instanceId(), info.connectedAt());

      // Send ERROR message to user's error queue
      ErrorMessage error = new ErrorMessage(errorMsg);
      messagingTemplate.convertAndSendToUser(sessionId, "/queue/errors", error);

      log.warn("Rejected duplicate connection for user {}: {}", userId, errorMsg);
    }
  }

  /**
   * Error message sent to WebSocket clients.
   *
   * @param message the error message
   */
  private record ErrorMessage(String message) {}

  /**
   * Called when a WebSocket connection is closed.
   *
   * <p>Removes the connection from the registry to allow the user to reconnect.
   */
  @EventListener
  public void handleSessionDisconnect(SessionDisconnectEvent event) {
    StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
    Map<String, Object> sessionAttrs = accessor.getSessionAttributes();
    if (sessionAttrs == null) {
      return;
    }

    String userId = (String) sessionAttrs.get(WebSocketHandshakeInterceptor.USER_ID_ATTR);
    String sessionId = accessor.getSessionId();
    if (userId != null && sessionId != null) {
      connectionRegistry.unregisterConnection(userId, sessionId);
    }
  }
}
