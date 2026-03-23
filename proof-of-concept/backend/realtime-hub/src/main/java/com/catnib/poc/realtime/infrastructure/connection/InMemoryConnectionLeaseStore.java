package com.catnib.poc.realtime.infrastructure.connection;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

/** In-memory atomic lease store for desktop and tests without Redis. */
@Component
public class InMemoryConnectionLeaseStore implements ConnectionLeaseStore {

  private final ConcurrentMap<String, LeaseEntry> leases = new ConcurrentHashMap<>();

  @Override
  public AcquireResult acquire(
      String tenantId, String userId, ConnectionInfo connectionInfo, Duration ttl) {
    String key = key(tenantId, userId);
    long now = Instant.now().toEpochMilli();
    long expiresAt = now + ttl.toMillis();

    LeaseEntry entry =
        leases.compute(
            key,
            (unused, existing) -> {
              if (existing == null || existing.expiresAtMillis <= now) {
                return new LeaseEntry(connectionInfo, expiresAt);
              }
              return existing;
            });

    if (entry == null) {
      return AcquireResult.alreadyExists(connectionInfo);
    }
    if (entry.connectionInfo.sessionId().equals(connectionInfo.sessionId())) {
      return AcquireResult.acquired();
    }
    return AcquireResult.alreadyExists(entry.connectionInfo);
  }

  @Override
  public boolean refreshIfOwner(String tenantId, String userId, String sessionId, Duration ttl) {
    String key = key(tenantId, userId);
    long now = Instant.now().toEpochMilli();
    long expiresAt = now + ttl.toMillis();

    LeaseEntry refreshed =
        leases.compute(
            key,
            (unused, existing) -> {
              if (existing == null || existing.expiresAtMillis <= now) {
                return existing;
              }
              if (!existing.connectionInfo.sessionId().equals(sessionId)) {
                return existing;
              }
              return new LeaseEntry(existing.connectionInfo, expiresAt);
            });

    return refreshed != null
        && refreshed.expiresAtMillis > now
        && refreshed.connectionInfo.sessionId().equals(sessionId);
  }

  @Override
  public boolean releaseIfOwner(String tenantId, String userId, String sessionId) {
    String key = key(tenantId, userId);
    LeaseEntry existing = leases.get(key);
    if (existing == null) {
      return false;
    }
    if (!existing.connectionInfo.sessionId().equals(sessionId)) {
      return false;
    }
    return leases.remove(key, existing);
  }

  @Override
  public Optional<ConnectionInfo> get(String tenantId, String userId) {
    String key = key(tenantId, userId);
    LeaseEntry existing = leases.get(key);
    if (existing == null) {
      return Optional.empty();
    }
    long now = Instant.now().toEpochMilli();
    if (existing.expiresAtMillis <= now) {
      leases.remove(key, existing);
      return Optional.empty();
    }
    return Optional.of(existing.connectionInfo);
  }

  int cleanupExpiredEntries(Instant now) {
    long nowMillis = now.toEpochMilli();
    List<Map.Entry<String, LeaseEntry>> expiredEntries =
        leases.entrySet().stream()
            .filter(entry -> entry.getValue().expiresAtMillis <= nowMillis)
            .map(entry -> Map.entry(entry.getKey(), entry.getValue()))
            .toList();
    int removed = 0;
    for (Map.Entry<String, LeaseEntry> entry : expiredEntries) {
      if (leases.remove(entry.getKey(), entry.getValue())) {
        removed++;
      }
    }
    return removed;
  }

  void cleanupExpiredEntries() {
    cleanupExpiredEntries(Instant.now());
  }

  int leaseCount() {
    return leases.size();
  }

  private String key(String tenantId, String userId) {
    return "ws:lease:" + tenantId + ":" + userId;
  }

  private record LeaseEntry(ConnectionInfo connectionInfo, long expiresAtMillis) {}
}
