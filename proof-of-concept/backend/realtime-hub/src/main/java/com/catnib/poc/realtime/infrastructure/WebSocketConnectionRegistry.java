package com.catnib.poc.realtime.infrastructure;

import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.AcquireResult;
import com.catnib.poc.realtime.infrastructure.connection.ConnectionLeaseStore.ConnectionInfo;
import com.catnib.poc.realtime.infrastructure.connection.WebSocketLeaseProperties;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/** Distributed registry backed by atomic connection leases keyed by tenant and user. */
@Component
@EnableConfigurationProperties(WebSocketLeaseProperties.class)
public class WebSocketConnectionRegistry {

  private final ConnectionLeaseStore connectionLeaseStore;
  private final WebSocketLeaseProperties leaseProperties;
  private final String instanceId;
  private final Map<String, SessionSubjectBinding> sessionSubjects = new ConcurrentHashMap<>();

  public WebSocketConnectionRegistry(
      ConnectionLeaseStore connectionLeaseStore,
      WebSocketLeaseProperties leaseProperties,
      @Value("${spring.application.name:realtime-hub}") String applicationName,
      @Value("${HOSTNAME:unknown}") String hostname) {
    this.connectionLeaseStore = connectionLeaseStore;
    this.leaseProperties = leaseProperties;
    this.instanceId = applicationName + "-" + hostname;
  }

  public AcquireResult tryAcquireConnection(String tenantId, String userId, String sessionId) {
    ConnectionInfo info = new ConnectionInfo(sessionId, instanceId, Instant.now());
    AcquireResult result =
        connectionLeaseStore.acquire(tenantId, userId, info, leaseProperties.getTtl());
    if (result.status() == ConnectionLeaseStore.AcquireStatus.ACQUIRED) {
      sessionSubjects.put(sessionId, new SessionSubjectBinding(sessionId, tenantId, userId));
    }
    return result;
  }

  public boolean refreshLease(String tenantId, String userId, String sessionId) {
    return connectionLeaseStore.refreshIfOwner(
        tenantId, userId, sessionId, leaseProperties.getTtl());
  }

  public boolean unregisterConnection(String tenantId, String userId, String sessionId) {
    boolean released = connectionLeaseStore.releaseIfOwner(tenantId, userId, sessionId);
    removeLocalBinding(sessionId);
    return released;
  }

  public void removeLocalBinding(String sessionId) {
    sessionSubjects.remove(sessionId);
  }

  public boolean isActiveSession(String tenantId, String userId, String sessionId) {
    return connectionLeaseStore
        .get(tenantId, userId)
        .map(info -> info.sessionId().equals(sessionId))
        .orElse(false);
  }

  public Optional<ConnectionInfo> getActiveConnection(String tenantId, String userId) {
    return connectionLeaseStore.get(tenantId, userId);
  }

  public Collection<SessionSubjectBinding> activeSessionSubjects() {
    return sessionSubjects.values();
  }

  public boolean isActiveSessionEnforced() {
    return leaseProperties.isEnforceActiveSession();
  }

  public record SessionSubjectBinding(String sessionId, String tenantId, String userId) {}
}
