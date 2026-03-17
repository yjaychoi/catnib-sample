package com.catnib.poc.realtime.event;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.infrastructure.event.WebSocketSessionEventListener;
import com.catnib.poc.realtime.security.WebSocketHandshakeInterceptor;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/** Unit tests for {@link WebSocketSessionEventListener}. */
@SuppressWarnings("NullAway.Init")
class WebSocketSessionEventListenerTest {

  private WebSocketConnectionRegistry connectionRegistry;
  private WebSocketSessionEventListener listener;

  @BeforeEach
  void setUp() {
    connectionRegistry = mock(WebSocketConnectionRegistry.class);
    listener = new WebSocketSessionEventListener(connectionRegistry);
  }

  @Test
  void disconnectReleasesLeaseForOwnerSession() {
    when(connectionRegistry.unregisterConnection("tenant-1", "user-1", "session-1"))
        .thenReturn(true);

    listener.handleSessionDisconnect(
        new SessionDisconnectEvent(
            this,
            disconnectMessage("session-1", "tenant-1", "user-1"),
            "session-1",
            CloseStatus.NORMAL));

    verify(connectionRegistry).unregisterConnection("tenant-1", "user-1", "session-1");
  }

  @Test
  void disconnectWithoutSessionAttributesDoesNothing() {
    StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.DISCONNECT);
    accessor.setSessionId("session-1");
    accessor.setSessionAttributes(null);
    Message<byte[]> message =
        MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

    listener.handleSessionDisconnect(
        new SessionDisconnectEvent(this, message, "session-1", CloseStatus.NORMAL));

    verifyNoInteractions(connectionRegistry);
  }

  private Message<byte[]> disconnectMessage(String sessionId, String tenantId, String userId) {
    StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.DISCONNECT);
    accessor.setSessionId(sessionId);
    Map<String, Object> sessionAttributes = new HashMap<>();
    sessionAttributes.put(WebSocketHandshakeInterceptor.TENANT_ID_ATTR, tenantId);
    sessionAttributes.put(WebSocketHandshakeInterceptor.USER_ID_ATTR, userId);
    accessor.setSessionAttributes(sessionAttributes);
    return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
  }
}
