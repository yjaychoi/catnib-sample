package com.catnib.poc.common.event;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
class KafkaEventBusIntegrationTest {

  @Container
  static final KafkaContainer kafka =
      new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.4.0"));

  private KafkaTemplate<String, String> kafkaTemplate;
  private DefaultKafkaConsumerFactory<String, String> consumerFactory;

  @BeforeEach
  void setUp() {
    Map<String, Object> producerProps = new HashMap<>();
    producerProps.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
    producerProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
    producerProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);

    ProducerFactory<String, String> pf = new DefaultKafkaProducerFactory<>(producerProps);
    kafkaTemplate = new KafkaTemplate<>(pf);

    Map<String, Object> consumerProps = new HashMap<>();
    consumerProps.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
    consumerProps.put(ConsumerConfig.GROUP_ID_CONFIG, "eventbus-test-group");
    consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

    consumerFactory = new DefaultKafkaConsumerFactory<>(consumerProps);
  }

  @Test
  void publishAndReceive() throws Exception {
    KafkaEventBus bus = new KafkaEventBus(kafkaTemplate, consumerFactory, "test-group");
    CountDownLatch latch = new CountDownLatch(1);
    AtomicReference<TranslationUnitCreatedEvent> received = new AtomicReference<>();

    bus.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          received.set(event);
          latch.countDown();
        });

    TranslationUnitCreatedEvent event =
        TranslationUnitCreatedEvent.newBuilder()
            .setTmId("tm-123")
            .setTuId("tu-456")
            .setSourceLang("en")
            .setSourceSeg("Hello world")
            .setTenantId("tenant-123")
            .build();
    bus.publish(event);

    assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
    assertThat(received.get()).isNotNull();
    assertThat(received.get().getTmId()).isEqualTo("tm-123");
    assertThat(received.get().getTuId()).isEqualTo("tu-456");
    assertThat(received.get().getSourceLang()).isEqualTo("en");
  }
}
