package com.catnib.poc.realtime.event;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.realtime.infrastructure.session.ActiveSessionLeaseRefresher;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

class RealtimeFanoutSchedulerConfigTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(RealtimeFanoutSchedulerConfig.class))
          .withPropertyValues(
              "catnib.realtime.fanout.retry-scheduler-pool-size=3",
              "catnib.realtime.fanout.retry-scheduler-shutdown-timeout=7s");

  @Test
  void createsDedicatedFanoutRetrySchedulerSeparateFromLeaseRefreshScheduler() throws Exception {
    contextRunner.run(
        context -> {
          ThreadPoolTaskScheduler fanoutScheduler =
              context.getBean(
                  RealtimeFanoutSchedulerConfig.FANOUT_RETRY_TASK_SCHEDULER_BEAN,
                  ThreadPoolTaskScheduler.class);
          ThreadPoolTaskScheduler leaseRefreshScheduler =
              context.getBean(
                  RealtimeFanoutSchedulerConfig.LEASE_REFRESH_TASK_SCHEDULER_BEAN,
                  ThreadPoolTaskScheduler.class);

          assertThat(fanoutScheduler).isNotSameAs(leaseRefreshScheduler);
          assertThat(fanoutScheduler.getScheduledThreadPoolExecutor().getCorePoolSize())
              .isEqualTo(3);
          assertThat(fanoutScheduler.getScheduledThreadPoolExecutor().getRemoveOnCancelPolicy())
              .isTrue();
          assertThat(
                  fanoutScheduler
                      .getScheduledThreadPoolExecutor()
                      .getExecuteExistingDelayedTasksAfterShutdownPolicy())
              .isFalse();

          Method refreshMethod =
              ActiveSessionLeaseRefresher.class.getDeclaredMethod("refreshActiveLeases");
          Scheduled scheduled = refreshMethod.getAnnotation(Scheduled.class);
          assertThat(scheduled).isNotNull();
          assertThat(scheduled.scheduler())
              .isEqualTo(RealtimeFanoutSchedulerConfig.LEASE_REFRESH_TASK_SCHEDULER_BEAN);
        });
  }
}
