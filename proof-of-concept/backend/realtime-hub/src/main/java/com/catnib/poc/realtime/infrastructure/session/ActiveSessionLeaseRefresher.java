package com.catnib.poc.realtime.infrastructure.session;

import com.catnib.poc.realtime.event.RealtimeFanoutSchedulerConfig;
import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry;
import com.catnib.poc.realtime.infrastructure.WebSocketConnectionRegistry.SessionSubjectBinding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Periodically refreshes leases for live sessions to prevent active-session expiry. */
@Component
public class ActiveSessionLeaseRefresher {

  private static final Logger log = LoggerFactory.getLogger(ActiveSessionLeaseRefresher.class);

  private final WebSocketConnectionRegistry connectionRegistry;
  private final WebSocketSessionHandleRegistry sessionHandleRegistry;

  public ActiveSessionLeaseRefresher(
      WebSocketConnectionRegistry connectionRegistry,
      WebSocketSessionHandleRegistry sessionHandleRegistry) {
    this.connectionRegistry = connectionRegistry;
    this.sessionHandleRegistry = sessionHandleRegistry;
  }

  @Scheduled(
      fixedDelayString = "${catnib.websocket.connection-lease.refresh-interval:PT30S}",
      scheduler = RealtimeFanoutSchedulerConfig.LEASE_REFRESH_TASK_SCHEDULER_BEAN)
  void refreshActiveLeases() {
    for (SessionSubjectBinding binding : connectionRegistry.activeSessionSubjects()) {
      if (sessionHandleRegistry.get(binding.sessionId()).isEmpty()) {
        connectionRegistry.removeLocalBinding(binding.sessionId());
        log.debug(
            "Pruned stale local session binding {} (tenant={}, user={})",
            binding.sessionId(),
            binding.tenantId(),
            binding.userId());
        continue;
      }
      boolean refreshed =
          connectionRegistry.refreshLease(
              binding.tenantId(), binding.userId(), binding.sessionId());
      if (!refreshed) {
        log.debug(
            "Lease refresh skipped for session {} (tenant={}, user={})",
            binding.sessionId(),
            binding.tenantId(),
            binding.userId());
      }
    }
  }
}
