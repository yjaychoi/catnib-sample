package com.catnib.poc.platform.event;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration properties for Kafka-backed EventBus behavior. */
@ConfigurationProperties(prefix = "catnib.eventbus.kafka")
public class KafkaEventBusProperties {

  /**
   * Optional stable instance identifier used in Kafka consumer group IDs.
   *
   * <p>When empty, KafkaEventBus resolves identity from HOSTNAME, then falls back to a generated
   * startup token.
   */
  private String instanceId = "";

  public String getInstanceId() {
    return instanceId;
  }

  public void setInstanceId(String instanceId) {
    this.instanceId = instanceId;
  }
}
