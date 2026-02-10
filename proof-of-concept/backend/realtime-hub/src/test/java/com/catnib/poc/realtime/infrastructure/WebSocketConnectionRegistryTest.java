package com.catnib.poc.realtime.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireResult;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireStatus;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.ConnectionInfo;
import com.catnib.poc.realtime.infrastructure.connection.WebSocketLeaseProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unit tests for {@link WebSocketConnectionRegistry}. */
@ExtendWith(MockitoExtension.class)
@DisplayName("WebSocketConnectionRegistry")
@SuppressWarnings("NullAway.Init")
class WebSocketConnectionRegistryTest {

  @Mock private ConnectionLeaseStore leaseStore;

  private WebSocketConnectionRegistry registry;
  private WebSocketLeaseProperties leaseProperties;

  @BeforeEach
  void setUp() {
    leaseProperties = new WebSocketLeaseProperties();
    leaseProperties.setTtl(Duration.ofMinutes(5));
    leaseProperties.setEnforceActiveSession(true);
    registry =
        new WebSocketConnectionRegistry(leaseStore, leaseProperties, "test-app", "test-host");
  }

  @Test
  void tryAcquireConnection_tracksSessionWhenAcquired() {
    when(leaseStore.acquire(
            eq("tenant-1"), eq("user-1"), any(ConnectionInfo.class), eq(Duration.ofMinutes(5))))
        .thenReturn(AcquireResult.acquired());

    AcquireResult result = registry.tryAcquireConnection("tenant-1", "user-1", "session-1");

    assertThat(result.status()).isEqualTo(AcquireStatus.ACQUIRED);
    assertThat(registry.activeSessionSubjects())
        .extracting(WebSocketConnectionRegistry.SessionSubjectBinding::sessionId)
        .containsExactly("session-1");
  }

  @Test
  void tryAcquireConnection_duplicateDoesNotTrackNewSession() {
    ConnectionInfo existing = new ConnectionInfo("existing-session", "other-node", Instant.now());
    when(leaseStore.acquire(
            eq("tenant-1"), eq("user-1"), any(ConnectionInfo.class), any(Duration.class)))
        .thenReturn(AcquireResult.alreadyExists(existing));

    AcquireResult result = registry.tryAcquireConnection("tenant-1", "user-1", "session-2");

    assertThat(result.status()).isEqualTo(AcquireStatus.ALREADY_EXISTS);
    assertThat(result.existingConnection()).isEqualTo(existing);
    assertThat(registry.activeSessionSubjects()).isEmpty();
  }

  @Test
  void unregisterConnection_removesTrackedSessionWhenReleased() {
    when(leaseStore.acquire(
            eq("tenant-1"), eq("user-1"), any(ConnectionInfo.class), any(Duration.class)))
        .thenReturn(AcquireResult.acquired());
    registry.tryAcquireConnection("tenant-1", "user-1", "session-1");

    when(leaseStore.releaseIfOwner("tenant-1", "user-1", "session-1")).thenReturn(true);

    boolean released = registry.unregisterConnection("tenant-1", "user-1", "session-1");

    assertThat(released).isTrue();
    assertThat(registry.activeSessionSubjects()).isEmpty();
  }

  @Test
  void unregisterConnection_nonOwnerStillRemovesTrackedSession() {
    when(leaseStore.acquire(
            eq("tenant-1"), eq("user-1"), any(ConnectionInfo.class), any(Duration.class)))
        .thenReturn(AcquireResult.acquired());
    registry.tryAcquireConnection("tenant-1", "user-1", "session-1");

    when(leaseStore.releaseIfOwner("tenant-1", "user-1", "session-1")).thenReturn(false);

    boolean released = registry.unregisterConnection("tenant-1", "user-1", "session-1");

    assertThat(released).isFalse();
    assertThat(registry.activeSessionSubjects()).isEmpty();
  }

  @Test
  void removeLocalBinding_prunesOnlyRequestedSession() {
    when(leaseStore.acquire(
            eq("tenant-1"), eq("user-1"), any(ConnectionInfo.class), any(Duration.class)))
        .thenReturn(AcquireResult.acquired());
    when(leaseStore.acquire(
            eq("tenant-1"), eq("user-2"), any(ConnectionInfo.class), any(Duration.class)))
        .thenReturn(AcquireResult.acquired());
    registry.tryAcquireConnection("tenant-1", "user-1", "session-1");
    registry.tryAcquireConnection("tenant-1", "user-2", "session-2");

    registry.removeLocalBinding("session-1");

    assertThat(registry.activeSessionSubjects())
        .extracting(WebSocketConnectionRegistry.SessionSubjectBinding::sessionId)
        .containsExactly("session-2");
  }

  @Test
  void isActiveSession_matchesLeaseOwner() {
    when(leaseStore.get("tenant-1", "user-1"))
        .thenReturn(
            Optional.of(new ConnectionInfo("session-1", "test-app-test-host", Instant.now())));

    assertThat(registry.isActiveSession("tenant-1", "user-1", "session-1")).isTrue();
    assertThat(registry.isActiveSession("tenant-1", "user-1", "session-2")).isFalse();
  }

  @Test
  void refreshLease_delegatesToStoreWithConfiguredTtl() {
    when(leaseStore.refreshIfOwner("tenant-1", "user-1", "session-1", Duration.ofMinutes(5)))
        .thenReturn(true);

    boolean refreshed = registry.refreshLease("tenant-1", "user-1", "session-1");

    assertThat(refreshed).isTrue();
    verify(leaseStore).refreshIfOwner("tenant-1", "user-1", "session-1", Duration.ofMinutes(5));
  }

  @Test
  void getActiveConnection_readsFromLeaseStore() {
    ConnectionInfo info = new ConnectionInfo("session-1", "instance-1", Instant.now());
    when(leaseStore.get("tenant-1", "user-1")).thenReturn(Optional.of(info));

    Optional<ConnectionInfo> result = registry.getActiveConnection("tenant-1", "user-1");

    assertThat(result).contains(info);
  }

  @Test
  void activeSessionEnforcement_usesPropertyValue() {
    assertThat(registry.isActiveSessionEnforced()).isTrue();

    leaseProperties.setEnforceActiveSession(false);
    WebSocketConnectionRegistry nonEnforcedRegistry =
        new WebSocketConnectionRegistry(leaseStore, leaseProperties, "test-app", "test-host");

    assertThat(nonEnforcedRegistry.isActiveSessionEnforced()).isFalse();
  }
}
