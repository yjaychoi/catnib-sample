package com.catnib.poc.editor.infrastructure.grpc;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.grpc.GrpcProperties;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/**
 * Tests that verify gRPC configuration properties are correctly bound from application.yml.
 *
 * <p>Validates that both {@code catnib.grpc.deadline-default} and {@code
 * catnib.grpc.shutdown-timeout} are correctly parsed and applied to {@link GrpcProperties}.
 */
@SpringBootTest(classes = GrpcPropertiesTest.TestConfig.class)
@TestPropertySource(
    properties = {"catnib.grpc.deadline-default=3s", "catnib.grpc.shutdown-timeout=7s"})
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
  void defaultsShouldApplyWhenNotConfigured() {
    // Create properties with null values (simulating missing YAML config)
    GrpcProperties defaults = new GrpcProperties(null, null);

    assertThat(defaults.getDeadlineDefault())
        .isEqualTo(GrpcProperties.DEFAULT_DEADLINE)
        .isEqualTo(Duration.ofSeconds(5));

    assertThat(defaults.getShutdownTimeout())
        .isEqualTo(GrpcProperties.DEFAULT_SHUTDOWN_TIMEOUT)
        .isEqualTo(Duration.ofSeconds(5));
  }
}
