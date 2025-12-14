package com.catnib.poc.common.event;

import com.catnib.poc.common.SaasCondition;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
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
 * <p>Events are serialized to JSON and published to Kafka topics. Subscribers receive events
 * asynchronously via Kafka consumer containers.
 */
@Service
@Conditional(SaasCondition.class)
public class KafkaEventBus implements EventBus {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ConsumerFactory<String, String> consumerFactory;
    private final String consumerGroupId;
    private final Map<String, KafkaMessageListenerContainer<String, String>> containers =
            new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;

    public KafkaEventBus(
            KafkaTemplate<String, String> kafkaTemplate,
            ConsumerFactory<String, String> consumerFactory,
            @Value("${spring.kafka.consumer.group-id}") String consumerGroupId) {
        this.kafkaTemplate = kafkaTemplate;
        this.consumerFactory = consumerFactory;
        this.consumerGroupId = consumerGroupId;
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
    }

    @Override
    public void publish(String topic, DomainEvent event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            kafkaTemplate.send(topic, json);
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize DomainEvent", e);
        }
    }

    @Override
    public void subscribe(String topic, Consumer<DomainEvent> handler) {
        containers.computeIfAbsent(topic, key -> startListener(key, handler));
    }

    private KafkaMessageListenerContainer<String, String> startListener(
            String topic, Consumer<DomainEvent> handler) {
        ContainerProperties properties = new ContainerProperties(topic);
        // Use injected group ID with topic suffix for independent consumption per topic
        properties.setGroupId(consumerGroupId + "-" + topic.replace(".", "-"));
        properties.setMessageListener(
                (MessageListener<String, String>) record -> handleRecord(record, handler));
        KafkaMessageListenerContainer<String, String> container =
                new KafkaMessageListenerContainer<>(consumerFactory, properties);
        container.start();
        return container;
    }

    private void handleRecord(
            ConsumerRecord<String, String> record, Consumer<DomainEvent> handler) {
        try {
            DomainEvent event = objectMapper.readValue(record.value(), DomainEvent.class);
            handler.accept(event);
        } catch (Exception e) {
            throw new RuntimeException("Failed to deserialize DomainEvent", e);
        }
    }
}
