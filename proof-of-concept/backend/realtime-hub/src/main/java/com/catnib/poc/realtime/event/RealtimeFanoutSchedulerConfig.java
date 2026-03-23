package com.catnib.poc.realtime.event;

import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Duration;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** Managed scheduler configuration for realtime fan-out retry and lease-refresh work. */
@Configuration
@EnableConfigurationProperties(TranslationUnitFanoutProperties.class)
public class RealtimeFanoutSchedulerConfig {

  public static final String FANOUT_RETRY_TASK_SCHEDULER_BEAN = "fanoutRetryTaskScheduler";
  public static final String LEASE_REFRESH_TASK_SCHEDULER_BEAN = "leaseRefreshTaskScheduler";

  @Bean(name = FANOUT_RETRY_TASK_SCHEDULER_BEAN)
  ThreadPoolTaskScheduler fanoutRetryTaskScheduler(TranslationUnitFanoutProperties properties) {
    return buildScheduler(
        "realtime-fanout-retry-",
        properties.getRetrySchedulerPoolSize(),
        properties.getRetrySchedulerShutdownTimeout(),
        true);
  }

  @Bean(name = LEASE_REFRESH_TASK_SCHEDULER_BEAN)
  ThreadPoolTaskScheduler leaseRefreshTaskScheduler() {
    return buildScheduler("realtime-lease-refresh-", 1, Duration.ofSeconds(5), false);
  }

  @Bean
  MeterBinder fanoutRetryTaskSchedulerMetrics(
      @Qualifier(FANOUT_RETRY_TASK_SCHEDULER_BEAN) ThreadPoolTaskScheduler scheduler) {
    return registry -> {
      registry.gauge(
          "catnib.realtime.fanout.retry-scheduler.active-threads",
          scheduler,
          taskScheduler -> scheduledExecutor(taskScheduler).getActiveCount());
      registry.gauge(
          "catnib.realtime.fanout.retry-scheduler.queue-depth",
          scheduler,
          taskScheduler -> scheduledExecutor(taskScheduler).getQueue().size());
      registry.gauge(
          "catnib.realtime.fanout.retry-scheduler.pool-size",
          scheduler,
          taskScheduler -> scheduledExecutor(taskScheduler).getPoolSize());
    };
  }

  private ThreadPoolTaskScheduler buildScheduler(
      String threadNamePrefix,
      int poolSize,
      Duration shutdownTimeout,
      boolean removeOnCancelPolicy) {
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setThreadNamePrefix(threadNamePrefix);
    scheduler.setPoolSize(poolSize);
    scheduler.setWaitForTasksToCompleteOnShutdown(false);
    scheduler.setAwaitTerminationSeconds(awaitTerminationSeconds(shutdownTimeout));
    scheduler.setRemoveOnCancelPolicy(removeOnCancelPolicy);
    scheduler.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    return scheduler;
  }

  private static ScheduledThreadPoolExecutor scheduledExecutor(ThreadPoolTaskScheduler scheduler) {
    return scheduler.getScheduledThreadPoolExecutor();
  }

  private static int awaitTerminationSeconds(Duration shutdownTimeout) {
    long millis = shutdownTimeout.toMillis();
    long roundedUpSeconds = Math.max(1L, (millis + 999L) / 1_000L);
    return Math.toIntExact(roundedUpSeconds);
  }
}
