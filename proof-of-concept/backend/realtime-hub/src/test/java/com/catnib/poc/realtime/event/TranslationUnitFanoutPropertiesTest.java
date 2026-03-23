package com.catnib.poc.realtime.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class TranslationUnitFanoutPropertiesTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(Config.class));

  @Configuration
  @EnableConfigurationProperties(TranslationUnitFanoutProperties.class)
  static class Config {}

  @Test
  void bindsDefaultSafetyValues() {
    contextRunner.run(
        context -> {
          assertThat(context).hasSingleBean(TranslationUnitFanoutProperties.class);
          TranslationUnitFanoutProperties properties =
              context.getBean(TranslationUnitFanoutProperties.class);

          assertThat(properties.isEnabled()).isTrue();
          assertThat(properties.getMaxAttempts()).isEqualTo(3);
          assertThat(properties.getInitialBackoff()).isEqualTo(Duration.ofMillis(250));
          assertThat(properties.getMaxBackoff()).isEqualTo(Duration.ofSeconds(5));
          assertThat(properties.getMultiplier()).isEqualTo(2.0d);
          assertThat(properties.isDlqEnabled()).isTrue();
          assertThat(properties.getMaxInflightRetries()).isEqualTo(256);
          assertThat(properties.getRetrySchedulerPoolSize()).isEqualTo(2);
          assertThat(properties.getRetrySchedulerShutdownTimeout())
              .isEqualTo(Duration.ofSeconds(5));
          assertThat(properties.getDesktopDeadLetterPath())
              .isEqualTo(
                  Path.of(
                      System.getProperty("user.home"),
                      ".catnib-poc",
                      "realtime-fanout-dead-letter.jsonl"));
          assertThat(properties.getDesktopDeadLetterMaxBytes()).isEqualTo(1_048_576L);
          assertThat(properties.getDesktopDeadLetterMaxRecords()).isEqualTo(1_000);
        });
  }

  @Test
  void bindsCustomOverrides() {
    contextRunner
        .withPropertyValues(
            "catnib.realtime.fanout.enabled=false",
            "catnib.realtime.fanout.max-attempts=5",
            "catnib.realtime.fanout.initial-backoff=50ms",
            "catnib.realtime.fanout.max-backoff=10s",
            "catnib.realtime.fanout.multiplier=3.0",
            "catnib.realtime.fanout.dlq-enabled=false",
            "catnib.realtime.fanout.max-inflight-retries=12",
            "catnib.realtime.fanout.retry-scheduler-pool-size=4",
            "catnib.realtime.fanout.retry-scheduler-shutdown-timeout=7s",
            "catnib.realtime.fanout.desktop-dead-letter-path=/tmp/catnib/dead-letter.jsonl",
            "catnib.realtime.fanout.desktop-dead-letter-max-bytes=2048",
            "catnib.realtime.fanout.desktop-dead-letter-max-records=25")
        .run(
            context -> {
              TranslationUnitFanoutProperties properties =
                  context.getBean(TranslationUnitFanoutProperties.class);

              assertThat(properties.isEnabled()).isFalse();
              assertThat(properties.getMaxAttempts()).isEqualTo(5);
              assertThat(properties.getInitialBackoff()).isEqualTo(Duration.ofMillis(50));
              assertThat(properties.getMaxBackoff()).isEqualTo(Duration.ofSeconds(10));
              assertThat(properties.getMultiplier()).isEqualTo(3.0d);
              assertThat(properties.isDlqEnabled()).isFalse();
              assertThat(properties.getMaxInflightRetries()).isEqualTo(12);
              assertThat(properties.getRetrySchedulerPoolSize()).isEqualTo(4);
              assertThat(properties.getRetrySchedulerShutdownTimeout())
                  .isEqualTo(Duration.ofSeconds(7));
              assertThat(properties.getDesktopDeadLetterPath())
                  .isEqualTo(Path.of("/tmp/catnib/dead-letter.jsonl"));
              assertThat(properties.getDesktopDeadLetterMaxBytes()).isEqualTo(2_048L);
              assertThat(properties.getDesktopDeadLetterMaxRecords()).isEqualTo(25);
            });
  }

  @Test
  void rejectsInvalidBackoffRange() {
    contextRunner
        .withPropertyValues(
            "catnib.realtime.fanout.initial-backoff=5s", "catnib.realtime.fanout.max-backoff=1s")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(context.getStartupFailure())
                  .hasStackTraceContaining(
                      "catnib.realtime.fanout.max-backoff must be >= initial-backoff");
            });
  }

  @Test
  void rejectsNonPositiveRetrySchedulerShutdownTimeout() {
    contextRunner
        .withPropertyValues("catnib.realtime.fanout.retry-scheduler-shutdown-timeout=0s")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(context.getStartupFailure())
                  .hasStackTraceContaining(
                      "catnib.realtime.fanout.retry-scheduler-shutdown-timeout must be > 0");
            });
  }
}
