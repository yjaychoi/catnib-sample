package com.catnib.poc.realtime.infrastructure.connection;

import com.catnib.poc.realtime.event.RealtimeFanoutSchedulerConfig;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ScheduledFuture;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

/** Managed cleanup lifecycle for in-memory websocket lease fallback state. */
@Component
public class InMemoryLeaseStoreCleanupLifecycle {

  private final InMemoryConnectionLeaseStore leaseStore;
  private final WebSocketLeaseProperties leaseProperties;
  private final TaskScheduler cleanupScheduler;
  private @Nullable ScheduledFuture<?> cleanupFuture;

  public InMemoryLeaseStoreCleanupLifecycle(
      InMemoryConnectionLeaseStore leaseStore,
      WebSocketLeaseProperties leaseProperties,
      @Qualifier(RealtimeFanoutSchedulerConfig.LEASE_REFRESH_TASK_SCHEDULER_BEAN)
          TaskScheduler cleanupScheduler) {
    this.leaseStore = leaseStore;
    this.leaseProperties = leaseProperties;
    this.cleanupScheduler = cleanupScheduler;
  }

  @PostConstruct
  void start() {
    cleanupFuture =
        cleanupScheduler.scheduleWithFixedDelay(
            leaseStore::cleanupExpiredEntries, leaseProperties.getRefreshInterval());
  }

  @PreDestroy
  void stop() {
    if (cleanupFuture != null) {
      cleanupFuture.cancel(false);
    }
  }
}
