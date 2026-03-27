package com.catnib.poc.platform.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.contracts.events.ResourcePermissionsChangedEvent;
import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.google.protobuf.Message;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
class KafkaEventBusIntegrationTest {

  @Container
  static final KafkaContainer kafka =
      // Keep the integration broker line aligned with docker-compose.yml and the documented
      // runtime.
      new KafkaContainer(DockerImageName.parse("apache/kafka:4.1.1"));

  private KafkaTemplate<String, String> kafkaTemplate;
  private DefaultKafkaConsumerFactory<String, String> consumerFactory;
  private SimpleMeterRegistry meterRegistry;
  private final List<KafkaEventBus> buses = new ArrayList<>();

  @BeforeEach
  void setUp() {
    Map<String, Object> producerProps = new HashMap<>();
    producerProps.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
    producerProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
    producerProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);

    ProducerFactory<String, String> pf = new DefaultKafkaProducerFactory<>(producerProps);
    kafkaTemplate = new KafkaTemplate<>(pf);
    meterRegistry = new SimpleMeterRegistry();

    Map<String, Object> consumerProps = new HashMap<>();
    consumerProps.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
    consumerProps.put(ConsumerConfig.GROUP_ID_CONFIG, "eventbus-test-group");
    consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

    consumerFactory = new DefaultKafkaConsumerFactory<>(consumerProps);
  }

  @AfterEach
  void tearDown() {
    buses.forEach(KafkaEventBus::shutdown);
    buses.clear();
    meterRegistry.close();
  }

  @Test
  void subscribeSameTopicMultipleHandlersAllHandlersReceive() throws Exception {
    String marker = "marker-" + UUID.randomUUID();
    KafkaEventBus bus = createBus("test-group-" + UUID.randomUUID(), "instance-a");
    CountDownLatch matchingDeliveries = new CountDownLatch(2);
    AtomicInteger handlerInvocations = new AtomicInteger();

    bus.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          if (marker.equals(event.getSourceSeg())) {
            handlerInvocations.incrementAndGet();
            matchingDeliveries.countDown();
          }
        });
    bus.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          if (marker.equals(event.getSourceSeg())) {
            handlerInvocations.incrementAndGet();
            matchingDeliveries.countDown();
          }
        });

    bus.publish(eventWithMarker(marker));

    assertThat(matchingDeliveries.await(10, TimeUnit.SECONDS)).isTrue();
    assertThat(handlerInvocations.get()).isEqualTo(2);
  }

  @Test
  void publishTwoInstancesWithDistinctInstanceIdsBroadcastsToBoth() throws Exception {
    String marker = "marker-" + UUID.randomUUID();
    String baseGroup = "test-group-" + UUID.randomUUID();
    KafkaEventBus first = createBus(baseGroup, "instance-a");
    KafkaEventBus second = createBus(baseGroup, "instance-b");
    CountDownLatch firstLatch = new CountDownLatch(1);
    CountDownLatch secondLatch = new CountDownLatch(1);

    first.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          if (marker.equals(event.getSourceSeg())) {
            firstLatch.countDown();
          }
        });
    second.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          if (marker.equals(event.getSourceSeg())) {
            secondLatch.countDown();
          }
        });

    first.publish(eventWithMarker(marker));

    assertThat(firstLatch.await(10, TimeUnit.SECONDS)).isTrue();
    assertThat(secondLatch.await(10, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void consumeSameRecordOneHandlerFailsOtherHandlersStillReceive() throws Exception {
    String marker = "marker-" + UUID.randomUUID();
    KafkaEventBus bus = createBus("test-group-" + UUID.randomUUID(), "instance-a");
    CountDownLatch failingHandlerLatch = new CountDownLatch(1);
    CountDownLatch healthyHandlerLatch = new CountDownLatch(1);

    bus.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          if (marker.equals(event.getSourceSeg())) {
            failingHandlerLatch.countDown();
            throw new IllegalStateException("handler boom");
          }
        });
    bus.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          if (marker.equals(event.getSourceSeg())) {
            healthyHandlerLatch.countDown();
          }
        });

    bus.publish(eventWithMarker(marker));

    assertThat(failingHandlerLatch.await(10, TimeUnit.SECONDS)).isTrue();
    assertThat(healthyHandlerLatch.await(10, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void subscribeSameTopicDifferentEventClassFailsClosed() {
    KafkaEventBus bus = createBus("test-group-" + UUID.randomUUID(), "instance-a");
    String topic = EventTopics.topicFor(TranslationUnitCreatedEvent.class);

    @SuppressWarnings("unchecked")
    Map<String, Class<? extends Message>> topicEventClasses =
        Objects.requireNonNull(
            (Map<String, Class<? extends Message>>)
                ReflectionTestUtils.getField(bus, "topicEventClasses"));
    topicEventClasses.put(topic, ResourcePermissionsChangedEvent.class);

    assertThatThrownBy(() -> bus.subscribe(TranslationUnitCreatedEvent.class, event -> {}))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(topic)
        .hasMessageContaining(ResourcePermissionsChangedEvent.class.getName());
  }

  private KafkaEventBus createBus(String baseGroup, String instanceId) {
    KafkaEventBusProperties properties = new KafkaEventBusProperties();
    properties.setInstanceId(instanceId);
    KafkaEventBus bus =
        new KafkaEventBus(kafkaTemplate, consumerFactory, baseGroup, properties, meterRegistry);
    buses.add(bus);
    return bus;
  }

  private TranslationUnitCreatedEvent eventWithMarker(String marker) {
    return TranslationUnitCreatedEvent.newBuilder()
        .setTmId("tm-123")
        .setTuId("tu-456")
        .setSourceLang("en")
        .setSourceSeg(marker)
        .setTenantId("tenant-123")
        .build();
  }
}
