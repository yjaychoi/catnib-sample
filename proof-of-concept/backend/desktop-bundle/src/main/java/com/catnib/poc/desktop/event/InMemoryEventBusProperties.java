package com.catnib.poc.desktop.event;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration for desktop in-memory EventBus dispatch executor. */
@ConfigurationProperties(prefix = "catnib.eventbus.inmemory")
public class InMemoryEventBusProperties {

  private int poolSize = 4;
  private int queueCapacity = 5000;
  private Duration shutdownTimeout = Duration.ofSeconds(5);

  public int getPoolSize() {
    return poolSize;
  }

  public void setPoolSize(int poolSize) {
    this.poolSize = poolSize;
  }

  public int getQueueCapacity() {
    return queueCapacity;
  }

  public void setQueueCapacity(int queueCapacity) {
    this.queueCapacity = queueCapacity;
  }

  public Duration getShutdownTimeout() {
    return shutdownTimeout;
  }

  public void setShutdownTimeout(Duration shutdownTimeout) {
    this.shutdownTimeout = shutdownTimeout;
  }
}
