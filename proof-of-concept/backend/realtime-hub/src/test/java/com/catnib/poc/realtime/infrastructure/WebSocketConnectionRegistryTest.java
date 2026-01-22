package com.catnib.poc.realtime.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry.ConnectionInfo;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests for {@link WebSocketConnectionRegistry}.
 *
 * <p>Verifies connection tracking logic including:
 *
 * <ul>
 *   <li>Successful registration when no existing connection
 *   <li>Rejection when user already has active connection
 *   <li>Proper cleanup on disconnect
 *   <li>Distributed state management via CacheStore
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("WebSocket Connection Registry")
class WebSocketConnectionRegistryTest {

  @Mock
  @SuppressWarnings("NullAway.Init")
  private CacheStore<Object> cacheStore;

  private WebSocketConnectionRegistry registry;
  private ObjectMapper objectMapper;

  @BeforeEach
  void setUp() {
    objectMapper = new ObjectMapper();
    objectMapper.findAndRegisterModules(); // Support for Instant serialization
    registry = new WebSocketConnectionRegistry(cacheStore, objectMapper, "test-app", "test-host");
  }

  @Test
  void tryRegisterConnection_noExistingConnection_registersSuccessfully() {
    // Given - no existing connection
    String userId = "user-123";
    String sessionId = UUID.randomUUID().toString();
    when(cacheStore.getIfPresent(anyString())).thenReturn(Optional.empty());

    // When
    Optional<ConnectionInfo> result = registry.tryRegisterConnection(userId, sessionId);

    // Then
    assertThat(result).isEmpty();

    // Verify connection was stored in cache
    ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<ConnectionInfo> infoCaptor = ArgumentCaptor.forClass(ConnectionInfo.class);
    ArgumentCaptor<CacheWriteOptions> optionsCaptor =
        ArgumentCaptor.forClass(CacheWriteOptions.class);

    verify(cacheStore).put(keyCaptor.capture(), infoCaptor.capture(), optionsCaptor.capture());

    assertThat(keyCaptor.getValue()).isEqualTo("ws:connection:user-123");
    assertThat(infoCaptor.getValue().sessionId()).isEqualTo(sessionId);
    assertThat(infoCaptor.getValue().instanceId()).isEqualTo("test-app-test-host");
    assertThat(infoCaptor.getValue().connectedAt()).isNotNull();
    assertThat(optionsCaptor.getValue().ttl()).isNotNull();
  }

  @Test
  void tryRegisterConnection_existingConnection_rejectsNewConnection() {
    // Given - user already has active connection
    String userId = "user-123";
    String existingSessionId = UUID.randomUUID().toString();
    String newSessionId = UUID.randomUUID().toString();

    ConnectionInfo existingConnection =
        new ConnectionInfo(existingSessionId, "other-instance", Instant.now());

    when(cacheStore.getIfPresent("ws:connection:user-123"))
        .thenReturn(Optional.of(existingConnection));

    // When
    Optional<ConnectionInfo> result = registry.tryRegisterConnection(userId, newSessionId);

    // Then
    assertThat(result).isPresent();
    assertThat(result.get().sessionId()).isEqualTo(existingSessionId);
    assertThat(result.get().instanceId()).isEqualTo("other-instance");

    // Verify no new connection was stored
    verify(cacheStore).getIfPresent("ws:connection:user-123");
  }

  @Test
  void unregisterConnection_matchingSessionId_removesConnection() {
    // Given - connection exists with matching sessionId
    String userId = "user-123";
    String sessionId = UUID.randomUUID().toString();

    ConnectionInfo existingConnection =
        new ConnectionInfo(sessionId, "test-instance", Instant.now());

    when(cacheStore.getIfPresent("ws:connection:user-123"))
        .thenReturn(Optional.of(existingConnection));

    // When
    registry.unregisterConnection(userId, sessionId);

    // Then
    verify(cacheStore).invalidate("ws:connection:user-123");
  }

  @Test
  void unregisterConnection_mismatchedSessionId_doesNotRemove() {
    // Given - connection exists but with different sessionId
    String userId = "user-123";
    String existingSessionId = UUID.randomUUID().toString();
    String attemptedSessionId = UUID.randomUUID().toString();

    ConnectionInfo existingConnection =
        new ConnectionInfo(existingSessionId, "test-instance", Instant.now());

    when(cacheStore.getIfPresent("ws:connection:user-123"))
        .thenReturn(Optional.of(existingConnection));

    // When
    registry.unregisterConnection(userId, attemptedSessionId);

    // Then
    verify(cacheStore).getIfPresent("ws:connection:user-123");
    // Should NOT invalidate since sessionId doesn't match
  }

  @Test
  void unregisterConnection_noExistingConnection_doesNothing() {
    // Given - no existing connection
    String userId = "user-123";
    String sessionId = UUID.randomUUID().toString();

    when(cacheStore.getIfPresent(anyString())).thenReturn(Optional.empty());

    // When
    registry.unregisterConnection(userId, sessionId);

    // Then
    verify(cacheStore).getIfPresent("ws:connection:user-123");
    // Should not attempt to invalidate
  }

  @Test
  void tryRegisterConnection_corruptedCacheData_allowsNewConnection() {
    // Given - corrupted data in cache (invalid JSON)
    String userId = "user-123";
    String sessionId = UUID.randomUUID().toString();

    // Return something that can't be deserialized to ConnectionInfo
    when(cacheStore.getIfPresent("ws:connection:user-123"))
        .thenReturn(Optional.of("corrupted-data"));

    // When
    Optional<ConnectionInfo> result = registry.tryRegisterConnection(userId, sessionId);

    // Then - should allow new connection despite corrupted data
    assertThat(result).isEmpty();

    // Verify new connection was stored
    verify(cacheStore).put(eq("ws:connection:user-123"), any(), any(CacheWriteOptions.class));
  }

  @Test
  void connectionInfo_serialization_worksCorrectly() throws Exception {
    // Given
    ConnectionInfo info =
        new ConnectionInfo("session-123", "instance-abc", Instant.parse("2026-01-21T10:00:00Z"));

    // When
    String json = objectMapper.writeValueAsString(info);
    ConnectionInfo deserialized = objectMapper.readValue(json, ConnectionInfo.class);

    // Then
    assertThat(deserialized.sessionId()).isEqualTo("session-123");
    assertThat(deserialized.instanceId()).isEqualTo("instance-abc");
    assertThat(deserialized.connectedAt()).isEqualTo(Instant.parse("2026-01-21T10:00:00Z"));
  }
}
