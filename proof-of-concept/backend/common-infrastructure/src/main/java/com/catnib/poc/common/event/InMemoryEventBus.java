package com.catnib.poc.common.event;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("desktop")
public class InMemoryEventBus implements EventBus {

    private final Map<String, List<Consumer<String>>> subscribers = new ConcurrentHashMap<>();

    @Override
    public void publish(String topic, String payload) {
        subscribers.getOrDefault(topic, List.of()).forEach(handler -> handler.accept(payload));
    }

    @Override
    public void subscribe(String topic, Consumer<String> handler) {
        subscribers.computeIfAbsent(topic, key -> new CopyOnWriteArrayList<>()).add(handler);
    }
}
