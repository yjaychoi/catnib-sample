package com.catnib.poc.realtime.infrastructure.session;

import java.io.IOException;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

/** Tracks live WebSocket session handles for server-side enforcement actions. */
@Component
public class WebSocketSessionHandleRegistry {

  private static final Logger log = LoggerFactory.getLogger(WebSocketSessionHandleRegistry.class);

  private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

  public void register(WebSocketSession session) {
    sessions.put(session.getId(), session);
  }

  public void unregister(String sessionId) {
    sessions.remove(sessionId);
  }

  public Optional<WebSocketSession> get(String sessionId) {
    return Optional.ofNullable(sessions.get(sessionId));
  }

  public Collection<String> activeSessionIds() {
    return sessions.keySet();
  }

  public boolean closeSession(String sessionId, CloseStatus status) {
    WebSocketSession session = sessions.get(sessionId);
    if (session == null) {
      return false;
    }
    if (!session.isOpen()) {
      unregister(sessionId);
      return false;
    }
    try {
      session.close(status);
      return true;
    } catch (IOException e) {
      log.warn("Failed to close WebSocket session {}: {}", sessionId, e.getMessage());
      return false;
    }
  }
}
