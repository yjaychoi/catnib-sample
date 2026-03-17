package com.catnib.poc.realtime.infrastructure.event;

import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.security.WebSocketHandshakeInterceptor;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/** Listens to WebSocket disconnect events for owner-checked lease cleanup. */
@Component
public class WebSocketSessionEventListener {

  private static final Logger log = LoggerFactory.getLogger(WebSocketSessionEventListener.class);

  private final WebSocketConnectionRegistry connectionRegistry;

  public WebSocketSessionEventListener(WebSocketConnectionRegistry connectionRegistry) {
    this.connectionRegistry = connectionRegistry;
  }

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
    String tenantId = (String) sessionAttrs.get(WebSocketHandshakeInterceptor.TENANT_ID_ATTR);
    String sessionId = accessor.getSessionId();
    if (userId != null && tenantId != null && sessionId != null) {
      boolean released = connectionRegistry.unregisterConnection(tenantId, userId, sessionId);
      if (!released) {
        log.debug(
            "Disconnect ignored for non-owner/expired session: tenant={} user={} session={}",
            tenantId,
            userId,
            sessionId);
      }
    }
  }
}
