package com.catnib.poc.common.event;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;
import org.springframework.kafka.listener.MessageListener;
import org.springframework.stereotype.Service;

@Service
@Profile("saas")
public class KafkaEventBus implements EventBus {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ConsumerFactory<String, String> consumerFactory;
    private final Map<String, KafkaMessageListenerContainer<String, String>> containers = new ConcurrentHashMap<>();

    public KafkaEventBus(KafkaTemplate<String, String> kafkaTemplate,
            ConsumerFactory<String, String> consumerFactory) {
        this.kafkaTemplate = kafkaTemplate;
        this.consumerFactory = consumerFactory;
    }

    @Override
    public void publish(String topic, String payload) {
        kafkaTemplate.send(topic, payload);
    }

    @Override
    public void subscribe(String topic, Consumer<String> handler) {
        containers.computeIfAbsent(topic, key -> startListener(key, handler));
    }

    private KafkaMessageListenerContainer<String, String> startListener(String topic, Consumer<String> handler) {
        ContainerProperties properties = new ContainerProperties(topic);
        properties.setMessageListener((MessageListener<String, String>) record -> handleRecord(record, handler));
        KafkaMessageListenerContainer<String, String> container = new KafkaMessageListenerContainer<>(consumerFactory,
                properties);
        container.start();
        return container;
    }

    private void handleRecord(ConsumerRecord<String, String> record, Consumer<String> handler) {
        handler.accept(record.value());
    }
}
