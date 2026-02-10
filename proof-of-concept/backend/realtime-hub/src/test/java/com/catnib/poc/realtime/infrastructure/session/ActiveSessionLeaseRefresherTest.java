package com.catnib.poc.realtime.infrastructure.session;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry.SessionSubjectBinding;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

/** Unit tests for {@link ActiveSessionLeaseRefresher}. */
@SuppressWarnings("NullAway.Init")
class ActiveSessionLeaseRefresherTest {

  private WebSocketConnectionRegistry connectionRegistry;
  private WebSocketSessionHandleRegistry sessionHandleRegistry;
  private ActiveSessionLeaseRefresher refresher;

  @BeforeEach
  void setUp() {
    connectionRegistry = mock(WebSocketConnectionRegistry.class);
    sessionHandleRegistry = mock(WebSocketSessionHandleRegistry.class);
    refresher = new ActiveSessionLeaseRefresher(connectionRegistry, sessionHandleRegistry);
  }

  @Test
  void refreshesOnlySessionsWithActiveHandles() {
    when(connectionRegistry.activeSessionSubjects())
        .thenReturn(
            List.of(
                new SessionSubjectBinding("session-1", "tenant-1", "user-1"),
                new SessionSubjectBinding("session-2", "tenant-2", "user-2")));
    when(sessionHandleRegistry.get("session-1"))
        .thenReturn(Optional.of(mock(WebSocketSession.class)));
    when(sessionHandleRegistry.get("session-2")).thenReturn(Optional.empty());
    when(connectionRegistry.refreshLease("tenant-1", "user-1", "session-1")).thenReturn(true);

    refresher.refreshActiveLeases();

    verify(connectionRegistry).activeSessionSubjects();
    verify(connectionRegistry).refreshLease("tenant-1", "user-1", "session-1");
    verify(connectionRegistry).removeLocalBinding("session-2");
    verifyNoMoreInteractions(connectionRegistry);
  }
}
