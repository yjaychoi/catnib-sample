package com.catnib.poc.editor.infrastructure.grpc;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.grpc.GrpcProperties;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.test.context.TestPropertySource;

/**
 * Tests that verify gRPC configuration properties are correctly bound from application.yml.
 *
 * <p>Validates that both {@code catnib.grpc.deadline-default} and {@code
 * catnib.grpc.shutdown-timeout} are correctly parsed and applied to {@link GrpcProperties}.
 */
@BaseSpringBootNoKafkaTest(classes = GrpcPropertiesTest.TestConfig.class)
@TestPropertySource(
    properties = {
      "catnib.grpc.deadline-default=3s",
      "catnib.grpc.shutdown-timeout=7s",
      "catnib.grpc.desktop-executor.core-pool-size=3",
      "catnib.grpc.desktop-executor.max-pool-size=7",
      "catnib.grpc.desktop-executor.queue-capacity=512",
      "catnib.grpc.desktop-executor.keep-alive=45s",
      "catnib.grpc.desktop-executor.allow-core-timeout=false",
      "catnib.grpc.desktop-executor.rejection-policy=CALLER_RUNS"
    })
class GrpcPropertiesTest {

  @Autowired private GrpcProperties properties;

  @EnableConfigurationProperties(GrpcProperties.class)
  static class TestConfig {}

  @Test
  void deadlineDefaultShouldBeConfigurable() {
    assertThat(properties.getDeadlineDefault()).isEqualTo(Duration.ofSeconds(3));
  }

  @Test
  void shutdownTimeoutShouldBeConfigurable() {
    assertThat(properties.getShutdownTimeout()).isEqualTo(Duration.ofSeconds(7));
  }

  @Test
  void desktopExecutorShouldBeConfigurable() {
    GrpcProperties.DesktopExecutorProperties desktop = properties.getDesktopExecutor();
    assertThat(desktop.getCorePoolSize()).isEqualTo(3);
    assertThat(desktop.getMaxPoolSize()).isEqualTo(7);
    assertThat(desktop.getQueueCapacity()).isEqualTo(512);
    assertThat(desktop.getKeepAlive()).isEqualTo(Duration.ofSeconds(45));
    assertThat(desktop.isAllowCoreTimeout()).isFalse();
    assertThat(desktop.getRejectionPolicy()).isEqualTo(GrpcProperties.RejectionPolicy.CALLER_RUNS);
  }

  @Test
  void defaultsShouldApplyWhenNotConfigured() {
    // Create properties with null values (simulating missing YAML config)
    GrpcProperties defaults = new GrpcProperties(null, null, null);

    assertThat(defaults.getDeadlineDefault())
        .isEqualTo(GrpcProperties.DEFAULT_DEADLINE)
        .isEqualTo(Duration.ofSeconds(5));

    assertThat(defaults.getShutdownTimeout())
        .isEqualTo(GrpcProperties.DEFAULT_SHUTDOWN_TIMEOUT)
        .isEqualTo(Duration.ofSeconds(5));

    assertThat(defaults.getDesktopExecutor().getCorePoolSize()).isEqualTo(2);
    assertThat(defaults.getDesktopExecutor().getMaxPoolSize()).isEqualTo(6);
    assertThat(defaults.getDesktopExecutor().getQueueCapacity()).isEqualTo(256);
    assertThat(defaults.getDesktopExecutor().getKeepAlive()).isEqualTo(Duration.ofSeconds(30));
    assertThat(defaults.getDesktopExecutor().isAllowCoreTimeout()).isTrue();
    assertThat(defaults.getDesktopExecutor().getRejectionPolicy())
        .isEqualTo(GrpcProperties.RejectionPolicy.ABORT);
  }
}
