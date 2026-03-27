package com.catnib.poc.platform.ratelimit;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.concurrent.ScheduledFuture;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

/** Managed cleanup infrastructure for in-memory fallback rate-limit state. */
@Configuration
public class InMemoryFallbackCleanupConfig {

  public static final String IN_MEMORY_FALLBACK_CLEANUP_TASK_SCHEDULER_BEAN =
      "inMemoryFallbackCleanupTaskScheduler";

  @Bean(name = IN_MEMORY_FALLBACK_CLEANUP_TASK_SCHEDULER_BEAN)
  ThreadPoolTaskScheduler inMemoryFallbackCleanupTaskScheduler() {
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setThreadNamePrefix("ratelimit-fallback-cleanup-");
    scheduler.setPoolSize(1);
    scheduler.setWaitForTasksToCompleteOnShutdown(false);
    scheduler.setAwaitTerminationSeconds(5);
    scheduler.setRemoveOnCancelPolicy(true);
    scheduler.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    return scheduler;
  }
}

/** Schedules bounded periodic cleanup for in-memory fallback limiter state. */
@Component
class InMemoryDistributedRateLimiterCleanupLifecycle {

  private static final Duration CLEANUP_INTERVAL = Duration.ofSeconds(30);

  private final InMemoryDistributedRateLimiter limiter;
  private final TaskScheduler cleanupScheduler;
  private @Nullable ScheduledFuture<?> cleanupFuture;

  InMemoryDistributedRateLimiterCleanupLifecycle(
      InMemoryDistributedRateLimiter limiter,
      @Qualifier(InMemoryFallbackCleanupConfig.IN_MEMORY_FALLBACK_CLEANUP_TASK_SCHEDULER_BEAN)
          TaskScheduler cleanupScheduler) {
    this.limiter = limiter;
    this.cleanupScheduler = cleanupScheduler;
  }

  @PostConstruct
  void start() {
    cleanupFuture =
        cleanupScheduler.scheduleWithFixedDelay(limiter::cleanupExpiredEntries, CLEANUP_INTERVAL);
  }

  @PreDestroy
  void stop() {
    if (cleanupFuture != null) {
      cleanupFuture.cancel(false);
    }
  }
}
