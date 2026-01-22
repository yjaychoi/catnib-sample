package com.catnib.poc.realtime.infrastructure;

import com.catnib.poc.common.cache.CacheStore;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Distributed WebSocket connection registry using Redis.
 *
 * <p>Tracks active connections per user across all realtime-hub instances to enforce connection
 * limits in HA scenarios. Uses {@link CacheStore} for distributed state management.
 *
 * <p>Connection tracking:
 *
 * <ul>
 *   <li>Each user can have exactly one concurrent connection
 *   <li>Connection info stored in Redis with 2-hour TTL for auto-cleanup
 *   <li>Works across multiple realtime-hub instances (HA scale-out)
 * </ul>
 */
@Component
public class WebSocketConnectionRegistry {

  private static final Logger log = LoggerFactory.getLogger(WebSocketConnectionRegistry.class);
  private static final String CONNECTION_KEY_PREFIX = "ws:connection:";
  private static final Duration CONNECTION_TTL = Duration.ofHours(2);

  private final CacheStore<Object> cacheStore;
  private final ObjectMapper objectMapper;
  private final String instanceId;

  public WebSocketConnectionRegistry(
      CacheStore<Object> cacheStore,
      ObjectMapper objectMapper,
      @Value("${spring.application.name:realtime-hub}") String applicationName,
      @Value("${HOSTNAME:unknown}") String hostname) {
    this.cacheStore = cacheStore;
    this.objectMapper = objectMapper;
    this.instanceId = applicationName + "-" + hostname;
  }

  /**
   * Attempts to register a new connection for a user.
   *
   * <p>If the user already has an active connection, returns the existing connection info.
   * Otherwise, registers the new connection and returns empty.
   *
   * @param userId the user ID
   * @param sessionId the WebSocket session ID
   * @return empty if registration succeeds, existing connection info if user already connected
   */
  public Optional<ConnectionInfo> tryRegisterConnection(String userId, String sessionId) {
    String key = CONNECTION_KEY_PREFIX + userId;

    // Check if user already has a connection
    Optional<Object> existing = cacheStore.getIfPresent(key);
    if (existing.isPresent()) {
      try {
        ConnectionInfo existingConn =
            objectMapper.convertValue(existing.get(), ConnectionInfo.class);
        log.warn(
            "User {} already has active connection: sessionId={}, instance={}",
            userId,
            existingConn.sessionId(),
            existingConn.instanceId());
        return Optional.of(existingConn);
      } catch (Exception e) {
        log.error("Failed to deserialize existing connection info for user {}", userId, e);
        // Fall through and allow new connection (corrupted data)
      }
    }

    // Register new connection
    ConnectionInfo info = new ConnectionInfo(sessionId, instanceId, Instant.now());
    CacheWriteOptions options = CacheWriteOptions.withTtl(CONNECTION_TTL);
    cacheStore.put(key, info, options);

    log.info("Registered WebSocket connection for user {}: sessionId={}", userId, sessionId);
    return Optional.empty();
  }

  /**
   * Unregisters a connection for a user.
   *
   * <p>Only removes the connection if the sessionId matches the stored sessionId. This prevents
   * accidentally removing a newer connection that replaced an older one.
   *
   * @param userId the user ID
   * @param sessionId the session ID to unregister (must match stored sessionId)
   */
  public void unregisterConnection(String userId, String sessionId) {
    String key = CONNECTION_KEY_PREFIX + userId;

    // Only remove if sessionId matches (prevents removing newer connection)
    Optional<Object> existing = cacheStore.getIfPresent(key);
    if (existing.isPresent()) {
      try {
        ConnectionInfo info = objectMapper.convertValue(existing.get(), ConnectionInfo.class);
        if (info.sessionId().equals(sessionId)) {
          cacheStore.invalidate(key);
          log.info(
              "Unregistered WebSocket connection for user {}: sessionId={}", userId, sessionId);
        } else {
          log.debug(
              "Skipping unregister for user {} - sessionId mismatch (expected={}, got={})",
              userId,
              info.sessionId(),
              sessionId);
        }
      } catch (Exception e) {
        log.error("Failed to deserialize connection info during unregister for user {}", userId, e);
        // Invalidate anyway to prevent leaked connections
        cacheStore.invalidate(key);
      }
    }
  }

  /**
   * Connection metadata stored in Redis.
   *
   * @param sessionId WebSocket session ID
   * @param instanceId realtime-hub instance ID
   * @param connectedAt timestamp when connection was established
   */
  public record ConnectionInfo(String sessionId, String instanceId, Instant connectedAt) {}
}
