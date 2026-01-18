package com.catnib.poc.common.event;

import com.catnib.poc.common.SaasCondition;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.util.JsonFormat;
import jakarta.annotation.PreDestroy;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Conditional;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;
import org.springframework.kafka.listener.MessageListener;
import org.springframework.stereotype.Service;

/**
 * Kafka-backed implementation of {@link EventBus} for SaaS deployment.
 *
 * <p>Events are serialized to JSON using Protobuf's {@link JsonFormat} and published to Kafka
 * topics. Topic names are derived from event class names via {@link EventTopics}.
 *
 * <p>This implementation uses JSON serialization for debugging convenience. To integrate a schema
 * registry later, replace {@link JsonFormat} with binary protobuf serialization.
 */
@Service
@Conditional(SaasCondition.class)
@ConditionalOnProperty(name = "catnib.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaEventBus implements EventBus {

  private static final Logger log = LoggerFactory.getLogger(KafkaEventBus.class);

  private final KafkaTemplate<String, String> kafkaTemplate;
  private final ConsumerFactory<String, String> consumerFactory;
  private final String consumerGroupId;
  private final Map<String, KafkaMessageListenerContainer<String, String>> containers =
      new ConcurrentHashMap<>();
  private final JsonFormat.Printer jsonPrinter;

  public KafkaEventBus(
      KafkaTemplate<String, String> kafkaTemplate,
      ConsumerFactory<String, String> consumerFactory,
      @Value("${spring.kafka.consumer.group-id}") String consumerGroupId) {
    this.kafkaTemplate = kafkaTemplate;
    this.consumerFactory = consumerFactory;
    this.consumerGroupId = consumerGroupId;
    this.jsonPrinter = JsonFormat.printer().omittingInsignificantWhitespace();
  }

  @PreDestroy
  public void shutdown() {
    log.info("Stopping {} Kafka listener containers", containers.size());
    containers
        .values()
        .forEach(
            container -> {
              try {
                container.stop();
              } catch (Exception e) {
                log.error("Failed to stop Kafka listener container: {}", e.getMessage(), e);
              }
            });
    containers.clear();
    log.info("All Kafka listener containers stopped");
  }

  @Override
  public <E extends Message> void publish(E event) {
    String topic = EventTopics.topicFor(event.getClass());
    try {
      String json = jsonPrinter.print(event);
      var unused = kafkaTemplate.send(topic, json);
      log.debug("Published {} to {}", event.getClass().getSimpleName(), topic);
    } catch (Exception e) {
      throw new RuntimeException("Failed to serialize protobuf event", e);
    }
  }

  @Override
  public <E extends Message> void subscribe(Class<E> eventClass, Consumer<E> handler) {
    String topic = EventTopics.topicFor(eventClass);
    containers.computeIfAbsent(topic, key -> startListener(key, eventClass, handler));
    log.info("Subscribed to {} for {}", topic, eventClass.getSimpleName());
  }

  private <E extends Message> KafkaMessageListenerContainer<String, String> startListener(
      String topic, Class<E> eventClass, Consumer<E> handler) {
    ContainerProperties properties = new ContainerProperties(topic);
    // Use injected group ID with topic suffix for independent consumption per topic
    properties.setGroupId(consumerGroupId + "-" + topic.replace(".", "-"));
    properties.setMessageListener(
        (MessageListener<String, String>) record -> handleRecord(record, eventClass, handler));
    KafkaMessageListenerContainer<String, String> container =
        new KafkaMessageListenerContainer<>(consumerFactory, properties);
    container.start();
    return container;
  }

  private <E extends Message> void handleRecord(
      ConsumerRecord<String, String> record, Class<E> eventClass, Consumer<E> handler) {
    try {
      E event = parseJson(record.value(), eventClass);
      handler.accept(event);
    } catch (InvalidProtocolBufferException e) {
      // Schema validation failed - throw descriptive exception
      throw new EventBusSchemaException(
          String.format(
              "Failed to deserialize %s from topic %s: Invalid JSON schema - %s",
              eventClass.getSimpleName(), record.topic(), e.getMessage()),
          e);
    } catch (Exception e) {
      // Other errors (reflection, handler failures)
      if (e instanceof EventBusSchemaException eventBusSchemaException) {
        throw eventBusSchemaException;
      }
      throw new EventBusDeserializationException(
          String.format(
              "Failed to process %s from topic %s: %s",
              eventClass.getSimpleName(), record.topic(), e.getMessage()),
          e);
    }
  }

  @SuppressWarnings("unchecked")
  private <E extends Message> E parseJson(String json, Class<E> eventClass) throws Exception {
    // Get the builder for this message type via reflection
    Method newBuilderMethod = eventClass.getMethod("newBuilder");
    Message.Builder builder = (Message.Builder) newBuilderMethod.invoke(null);
    JsonFormat.parser().ignoringUnknownFields().merge(json, builder);
    return (E) builder.build();
  }
}
