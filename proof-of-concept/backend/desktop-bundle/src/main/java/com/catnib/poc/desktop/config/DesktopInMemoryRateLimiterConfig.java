package com.catnib.poc.desktop.config;

import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.ratelimit.InMemoryDistributedRateLimiter;
import com.catnib.poc.platform.ratelimit.RateLimitProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.concurrent.ScheduledFuture;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

/** Desktop-owned in-memory rate-limiter wiring and cleanup lifecycle. */
@Configuration(proxyBeanMethods = false)
@Conditional(DesktopCondition.class)
@EnableConfigurationProperties(RateLimitProperties.class)
class DesktopInMemoryRateLimiterConfig {

  static final String IN_MEMORY_RATE_LIMITER_CLEANUP_TASK_SCHEDULER_BEAN =
      "desktopInMemoryRateLimiterCleanupTaskScheduler";

  @Bean
  InMemoryDistributedRateLimiter distributedRateLimiter(RateLimitProperties properties) {
    return new InMemoryDistributedRateLimiter(properties);
  }

  @Bean(name = IN_MEMORY_RATE_LIMITER_CLEANUP_TASK_SCHEDULER_BEAN)
  ThreadPoolTaskScheduler inMemoryRateLimiterCleanupTaskScheduler() {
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

/** Schedules bounded periodic cleanup for desktop in-memory limiter state. */
@Component
@Conditional(DesktopCondition.class)
class InMemoryDistributedRateLimiterCleanupLifecycle {

  private static final Duration CLEANUP_INTERVAL = Duration.ofSeconds(30);

  private final InMemoryDistributedRateLimiter limiter;
  private final TaskScheduler cleanupScheduler;
  private @Nullable ScheduledFuture<?> cleanupFuture;

  InMemoryDistributedRateLimiterCleanupLifecycle(
      InMemoryDistributedRateLimiter limiter,
      @Qualifier(
              DesktopInMemoryRateLimiterConfig.IN_MEMORY_RATE_LIMITER_CLEANUP_TASK_SCHEDULER_BEAN)
          TaskScheduler cleanupScheduler) {
    this.limiter = limiter;
    this.cleanupScheduler = cleanupScheduler;
  }

  @PostConstruct
  void start() {
    cleanupFuture =
        cleanupScheduler.scheduleWithFixedDelay(
            () -> limiter.cleanupExpiredEntries(), CLEANUP_INTERVAL);
  }

  @PreDestroy
  void stop() {
    if (cleanupFuture != null) {
      cleanupFuture.cancel(false);
    }
  }
}
