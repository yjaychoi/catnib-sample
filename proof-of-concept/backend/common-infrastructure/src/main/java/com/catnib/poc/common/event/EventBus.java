package com.catnib.poc.common.event;

import java.util.function.Consumer;

/**
 * Event bus abstraction for publishing and subscribing to domain events.
 * 
 * <p>
 * Desktop deployment uses {@link InMemoryEventBus}, while SaaS uses
 * {@link KafkaEventBus}.
 * Both implementations are interchangeable at runtime based on the active
 * Spring profile.
 *
 * <p>
 * Thread safety: Implementations must be thread-safe for concurrent
 * publish/subscribe calls.
 */
public interface EventBus {

    /**
     * Publishes a domain event to the specified topic.
     *
     * @param topic the topic/channel to publish to
     * @param event the domain event to publish
     */
    void publish(String topic, DomainEvent event);

    /**
     * Subscribes a handler to receive events from the specified topic.
     *
     * @param topic   the topic/channel to subscribe to
     * @param handler the consumer that will process received events
     */
    void subscribe(String topic, Consumer<DomainEvent> handler);
}
