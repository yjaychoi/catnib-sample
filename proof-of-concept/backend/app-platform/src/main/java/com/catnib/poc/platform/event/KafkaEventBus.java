package com.catnib.poc.platform.event;

import com.catnib.poc.platform.SaasCondition;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.util.JsonFormat;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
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
@EnableConfigurationProperties(KafkaEventBusProperties.class)
public class KafkaEventBus implements EventBus {

  private static final Logger log = LoggerFactory.getLogger(KafkaEventBus.class);
  private static final int MAX_GROUP_ID_LENGTH = 255;
  private static final Pattern NON_GROUP_ID_CHARS = Pattern.compile("[^a-zA-Z0-9._-]+");
  private static final Pattern MULTI_DASHES = Pattern.compile("-{2,}");

  private final KafkaTemplate<String, String> kafkaTemplate;
  private final ConsumerFactory<String, String> consumerFactory;
  private final String consumerGroupId;
  private final String instanceId;
  private final String instanceIdSource;
  private final Map<String, KafkaMessageListenerContainer<String, String>> containers =
      new ConcurrentHashMap<>();
  private final Map<String, List<Consumer<? extends Message>>> topicHandlers =
      new ConcurrentHashMap<>();
  private final Map<String, Class<? extends Message>> topicEventClasses = new ConcurrentHashMap<>();
  private final JsonFormat.Printer jsonPrinter;
  private final JsonFormat.Parser jsonParser;
  private final Counter publishSuccesses;
  private final Counter publishFailures;
  private final Timer publishLatency;

  public KafkaEventBus(
      KafkaTemplate<String, String> kafkaTemplate,
      ConsumerFactory<String, String> consumerFactory,
      @Value("${spring.kafka.consumer.group-id}") String consumerGroupId,
      KafkaEventBusProperties properties,
      MeterRegistry meterRegistry) {
    this.kafkaTemplate = kafkaTemplate;
    this.consumerFactory = consumerFactory;
    this.consumerGroupId = consumerGroupId;
    ResolvedInstanceIdentity resolvedInstanceIdentity = resolveInstanceIdentity(properties);
    this.instanceId = resolvedInstanceIdentity.instanceId();
    this.instanceIdSource = resolvedInstanceIdentity.source();
    this.jsonPrinter = JsonFormat.printer().omittingInsignificantWhitespace();
    this.jsonParser = JsonFormat.parser().ignoringUnknownFields();
    this.publishSuccesses =
        Counter.builder("catnib.eventbus.kafka.publish-successes")
            .description("Count of Kafka EventBus publish operations acknowledged by the broker")
            .register(meterRegistry);
    this.publishFailures =
        Counter.builder("catnib.eventbus.kafka.publish-failures")
            .description("Count of Kafka EventBus publish operations that failed before ack")
            .register(meterRegistry);
    this.publishLatency =
        Timer.builder("catnib.eventbus.kafka.publish-latency")
            .description("Latency of Kafka EventBus publish operations")
            .register(meterRegistry);
    log.info(
        "KafkaEventBus instance identity resolved to '{}' (source={})",
        instanceId,
        instanceIdSource);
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
    topicHandlers.clear();
    topicEventClasses.clear();
    log.info("All Kafka listener containers stopped");
  }

  @Override
  public <E extends Message> void publish(E event) {
    String topic = EventTopics.topicFor(event.getClass());
    String eventType = event.getClass().getSimpleName();
    long startNanos = System.nanoTime();
    try {
      String json = jsonPrinter.print(event);
      kafkaTemplate.send(topic, json).get();
      publishSuccesses.increment();
      log.debug(
          "Published {} to {} in {}ms",
          eventType,
          topic,
          TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      publishFailures.increment();
      throw publishFailure(
          eventType, topic, "Interrupted while waiting for Kafka broker acknowledgement", ex);
    } catch (ExecutionException ex) {
      publishFailures.increment();
      Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
      throw publishFailure(eventType, topic, "Kafka broker rejected the event publish", cause);
    } catch (Exception ex) {
      publishFailures.increment();
      throw publishFailure(eventType, topic, "Failed to publish event", ex);
    } finally {
      publishLatency.record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
    }
  }

  private EventBusPublishException publishFailure(
      String eventType, String topic, String summary, Throwable cause) {
    String sanitizedReason = sanitizeFailureMessage(cause);
    log.error(
        "{} for eventType={} topic={}: {}", summary, eventType, topic, sanitizedReason, cause);
    return new EventBusPublishException(
        "%s for %s on %s: %s".formatted(summary, eventType, topic, sanitizedReason), cause);
  }

  @Override
  public <E extends Message> void subscribe(Class<E> eventClass, Consumer<E> handler) {
    Objects.requireNonNull(eventClass, "eventClass cannot be null");
    Objects.requireNonNull(handler, "handler cannot be null");
    String topic = EventTopics.topicFor(eventClass);
    registerTopicEventClass(topic, eventClass);
    List<Consumer<? extends Message>> handlers =
        topicHandlers.computeIfAbsent(topic, key -> new CopyOnWriteArrayList<>());
    handlers.add(handler);
    containers.computeIfAbsent(topic, this::startListener);
    log.info(
        "Subscribed handler to topic {} for {} (handlers={})",
        topic,
        eventClass.getSimpleName(),
        handlers.size());
  }

  private KafkaMessageListenerContainer<String, String> startListener(String topic) {
    Class<? extends Message> eventClass = requireTopicEventClass(topic);
    ContainerProperties properties = new ContainerProperties(topic);
    String groupId = groupIdForTopic(topic);
    properties.setGroupId(groupId);
    properties.setMessageListener(
        (MessageListener<String, String>) record -> handleRecord(record, topic, eventClass));
    KafkaMessageListenerContainer<String, String> container =
        new KafkaMessageListenerContainer<>(consumerFactory, properties);
    container.start();
    log.info(
        "Started Kafka listener for topic {} with group {} (instance={}, source={})",
        topic,
        groupId,
        instanceId,
        instanceIdSource);
    return container;
  }

  private void handleRecord(
      ConsumerRecord<String, String> record, String topic, Class<? extends Message> eventClass) {
    try {
      Message event = parseJson(record.value(), eventClass);
      List<Consumer<? extends Message>> handlers = topicHandlers.get(topic);
      if (handlers == null || handlers.isEmpty()) {
        log.debug("No handlers registered for topic {}", topic);
        return;
      }
      for (Consumer<? extends Message> handler : handlers) {
        try {
          @SuppressWarnings("unchecked")
          Consumer<Message> typedHandler = (Consumer<Message>) handler;
          typedHandler.accept(event);
        } catch (Exception e) {
          log.error(
              "Event handler failed for {} on topic {}: {}",
              eventClass.getSimpleName(),
              topic,
              e.getMessage(),
              e);
        }
      }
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
    jsonParser.merge(json, builder);
    return (E) builder.build();
  }

  private void registerTopicEventClass(String topic, Class<? extends Message> eventClass) {
    Class<? extends Message> existing = topicEventClasses.putIfAbsent(topic, eventClass);
    if (existing != null && !existing.equals(eventClass)) {
      throw new IllegalStateException(
          String.format(
              "Topic %s is already registered for %s and cannot be re-used for %s",
              topic, existing.getName(), eventClass.getName()));
    }
  }

  private Class<? extends Message> requireTopicEventClass(String topic) {
    Class<? extends Message> eventClass = topicEventClasses.get(topic);
    if (eventClass == null) {
      throw new IllegalStateException("No event type registered for topic " + topic);
    }
    return eventClass;
  }

  private String groupIdForTopic(String topic) {
    String base = sanitizeGroupIdToken(consumerGroupId);
    String topicSlug = sanitizeGroupIdToken(topic.replace('.', '-'));
    String rawGroupId = base + "-" + instanceId + "-" + topicSlug;
    return truncateWithHash(rawGroupId);
  }

  private static String sanitizeGroupIdToken(String rawToken) {
    String normalized = sanitizeOptionalToken(rawToken);
    return normalized.isEmpty() ? "eventbus" : normalized;
  }

  private static String sanitizeFailureMessage(Throwable throwable) {
    String message = throwable.getMessage();
    String sanitized =
        (message == null || message.isBlank()) ? throwable.getClass().getSimpleName() : message;
    sanitized = sanitized.replace('\n', ' ').replace('\r', ' ').trim();
    return sanitized.length() <= 512 ? sanitized : sanitized.substring(0, 512);
  }

  private static String truncateWithHash(String value) {
    if (value.length() <= MAX_GROUP_ID_LENGTH) {
      return value;
    }
    String hash = shortHash(value);
    int prefixLength = MAX_GROUP_ID_LENGTH - hash.length() - 1;
    if (prefixLength < 1) {
      return hash.substring(0, Math.min(hash.length(), MAX_GROUP_ID_LENGTH));
    }
    return value.substring(0, prefixLength) + "-" + hash;
  }

  private static String shortHash(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
      StringBuilder hex = new StringBuilder();
      for (int i = 0; i < 6; i++) {
        hex.append(String.format("%02x", bytes[i]));
      }
      return hex.toString();
    } catch (NoSuchAlgorithmException e) {
      return Integer.toHexString(value.hashCode());
    }
  }

  private static ResolvedInstanceIdentity resolveInstanceIdentity(
      KafkaEventBusProperties properties) {
    String configured = sanitizeOptionalToken(properties.getInstanceId());
    if (!configured.isEmpty()) {
      return new ResolvedInstanceIdentity(configured, "property");
    }
    String hostname = sanitizeOptionalToken(System.getenv("HOSTNAME"));
    if (!hostname.isEmpty()) {
      return new ResolvedInstanceIdentity(hostname, "hostname");
    }
    String startupToken =
        sanitizeGroupIdToken("startup-" + UUID.randomUUID().toString().substring(0, 12));
    return new ResolvedInstanceIdentity(startupToken, "generated");
  }

  private static String sanitizeOptionalToken(String rawToken) {
    if (rawToken == null || rawToken.isBlank()) {
      return "";
    }
    String normalized = NON_GROUP_ID_CHARS.matcher(rawToken.trim()).replaceAll("-");
    normalized = MULTI_DASHES.matcher(normalized).replaceAll("-");
    return trimDelimiters(normalized);
  }

  private static String trimDelimiters(String value) {
    String normalized = value;
    while (normalized.startsWith("-") || normalized.startsWith(".") || normalized.startsWith("_")) {
      normalized = normalized.substring(1);
    }
    while (normalized.endsWith("-") || normalized.endsWith(".") || normalized.endsWith("_")) {
      normalized = normalized.substring(0, normalized.length() - 1);
    }
    return normalized;
  }

  private record ResolvedInstanceIdentity(String instanceId, String source) {}
}
