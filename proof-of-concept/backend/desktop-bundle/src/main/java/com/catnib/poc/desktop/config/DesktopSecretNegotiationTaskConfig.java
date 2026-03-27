package com.catnib.poc.desktop.config;

import com.catnib.poc.platform.DesktopCondition;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

/** Managed task infrastructure for desktop secret negotiation. */
@Configuration
@Conditional(DesktopCondition.class)
@ConditionalOnProperty(
    name = "catnib.desktop.secret-negotiation.enabled",
    havingValue = "true",
    matchIfMissing = false)
class DesktopSecretNegotiationTaskConfig {

  static final String SECRET_READ_EXECUTOR_BEAN = "desktopSecretNegotiationExecutor";
  static final String SECRET_TIMEOUT_SCHEDULER_BEAN = "desktopSecretNegotiationScheduler";

  @Bean(name = SECRET_READ_EXECUTOR_BEAN, destroyMethod = "shutdown")
  ExecutorService desktopSecretNegotiationExecutor() {
    return Executors.newSingleThreadExecutor(
        runnable -> {
          Thread thread = new Thread(runnable, "desktop-secret-negotiation");
          thread.setDaemon(true);
          return thread;
        });
  }

  @Bean(name = SECRET_TIMEOUT_SCHEDULER_BEAN, destroyMethod = "shutdown")
  ScheduledExecutorService desktopSecretNegotiationScheduler() {
    return new ScheduledThreadPoolExecutor(
        1,
        runnable -> {
          Thread thread = new Thread(runnable, "desktop-secret-negotiation-timeout");
          thread.setDaemon(true);
          return thread;
        });
  }
}
