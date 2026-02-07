package com.catnib.poc.realtime.infrastructure.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

/** Unit tests for {@link WebSocketSessionHandleRegistry}. */
class WebSocketSessionHandleRegistryTest {

  private WebSocketSessionHandleRegistry registry;

  @BeforeEach
  void setUp() {
    registry = new WebSocketSessionHandleRegistry();
  }

  @Test
  void registerAndUnregisterTracksSessionHandles() {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getId()).thenReturn("session-1");

    registry.register(session);
    assertThat(registry.get("session-1")).contains(session);

    registry.unregister("session-1");
    assertThat(registry.get("session-1")).isEmpty();
  }

  @Test
  void closeSession_closesOpenSession() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getId()).thenReturn("session-1");
    when(session.isOpen()).thenReturn(true);
    registry.register(session);

    boolean closed = registry.closeSession("session-1", CloseStatus.POLICY_VIOLATION);

    assertThat(closed).isTrue();
    verify(session).close(CloseStatus.POLICY_VIOLATION);
  }

  @Test
  void closeSession_removesClosedSessionHandle() {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getId()).thenReturn("session-1");
    when(session.isOpen()).thenReturn(false);
    registry.register(session);

    boolean closed = registry.closeSession("session-1", CloseStatus.POLICY_VIOLATION);

    assertThat(closed).isFalse();
    assertThat(registry.get("session-1")).isEmpty();
  }

  @Test
  void closeSession_handlesIoFailure() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getId()).thenReturn("session-1");
    when(session.isOpen()).thenReturn(true);
    registry.register(session);
    org.mockito.Mockito.doThrow(new IOException("boom"))
        .when(session)
        .close(CloseStatus.POLICY_VIOLATION);

    boolean closed = registry.closeSession("session-1", CloseStatus.POLICY_VIOLATION);

    assertThat(closed).isFalse();
    assertThat(registry.get("session-1")).contains(session);
  }
}
