package com.catnib.poc.realtime.infrastructure.connection;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Atomic lease storage for active WebSocket sessions. */
public interface ConnectionLeaseStore {

  AcquireResult acquire(
      String tenantId, String userId, ConnectionInfo connectionInfo, Duration ttl);

  boolean refreshIfOwner(String tenantId, String userId, String sessionId, Duration ttl);

  boolean releaseIfOwner(String tenantId, String userId, String sessionId);

  Optional<ConnectionInfo> get(String tenantId, String userId);

  record ConnectionInfo(String sessionId, String instanceId, Instant connectedAt) {}

  enum AcquireStatus {
    ACQUIRED,
    ALREADY_EXISTS
  }

  record AcquireResult(AcquireStatus status, @Nullable ConnectionInfo existingConnection) {

    public static AcquireResult acquired() {
      return new AcquireResult(AcquireStatus.ACQUIRED, null);
    }

    public static AcquireResult alreadyExists(ConnectionInfo existingConnection) {
      return new AcquireResult(AcquireStatus.ALREADY_EXISTS, existingConnection);
    }

    public static AcquireResult alreadyExistsUnknown() {
      return new AcquireResult(AcquireStatus.ALREADY_EXISTS, null);
    }
  }
}
