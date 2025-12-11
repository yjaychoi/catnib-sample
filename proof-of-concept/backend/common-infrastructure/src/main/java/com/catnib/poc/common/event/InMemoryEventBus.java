package com.catnib.poc.common.event;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * In-memory implementation of {@link EventBus} for desktop deployment.
 * 
 * <p>
 * Events are delivered synchronously to all subscribers on the publishing
 * thread.
 * This implementation is thread-safe for concurrent publish/subscribe
 * operations.
 */
@Service
@Profile("desktop")
public class InMemoryEventBus implements EventBus {

    private final Map<String, List<Consumer<DomainEvent>>> subscribers = new ConcurrentHashMap<>();

    @Override
    public void publish(String topic, DomainEvent event) {
        subscribers.getOrDefault(topic, List.of()).forEach(handler -> handler.accept(event));
    }

    @Override
    public void subscribe(String topic, Consumer<DomainEvent> handler) {
        subscribers.computeIfAbsent(topic, key -> new CopyOnWriteArrayList<>()).add(handler);
    }
}
