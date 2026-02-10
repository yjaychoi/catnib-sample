package com.catnib.poc.desktop.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class InMemoryEventBusPropertiesTest {

  @Test
  void defaultsMatchPlannedSafetyValues() {
    InMemoryEventBusProperties properties = new InMemoryEventBusProperties();

    assertThat(properties.getPoolSize()).isEqualTo(4);
    assertThat(properties.getQueueCapacity()).isEqualTo(5000);
    assertThat(properties.getShutdownTimeout()).isEqualTo(Duration.ofSeconds(5));
  }

  @Test
  void settersApplyCustomValues() {
    InMemoryEventBusProperties properties = new InMemoryEventBusProperties();
    properties.setPoolSize(2);
    properties.setQueueCapacity(64);
    properties.setShutdownTimeout(Duration.ofSeconds(3));

    assertThat(properties.getPoolSize()).isEqualTo(2);
    assertThat(properties.getQueueCapacity()).isEqualTo(64);
    assertThat(properties.getShutdownTimeout()).isEqualTo(Duration.ofSeconds(3));
  }
}
