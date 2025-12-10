package com.catnib.poc.editor.event;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.event.KafkaEventBus;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;

@EmbeddedKafka(partitions = 1, topics = "eventbus-test")
class KafkaEventBusTest {

    private KafkaTemplate<String, String> kafkaTemplate;
    private DefaultKafkaConsumerFactory<String, String> consumerFactory;

    @BeforeEach
    void setUp(EmbeddedKafkaBroker broker) {
        Map<String, Object> producerProps = KafkaTestUtils.producerProps(broker);
        ProducerFactory<String, String> pf = new DefaultKafkaProducerFactory<>(producerProps);
        kafkaTemplate = new KafkaTemplate<>(pf);

        Map<String, Object> consumerProps = KafkaTestUtils.consumerProps(broker, "eventbus-test-group", true);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        consumerFactory = new DefaultKafkaConsumerFactory<>(consumerProps);
    }

    @Test
    void publishAndReceive() throws Exception {
        KafkaEventBus bus = new KafkaEventBus(kafkaTemplate, consumerFactory);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> payload = new AtomicReference<>();

        bus.subscribe("eventbus-test", message -> {
            payload.set(message);
            latch.countDown();
        });

        bus.publish("eventbus-test", "hello-kafka");

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(payload.get()).isEqualTo("hello-kafka");
    }
}
