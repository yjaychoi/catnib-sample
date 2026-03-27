package com.catnib.poc.platform.event;

import com.google.protobuf.Message;
import java.util.function.Consumer;

/**
 * Event bus abstraction for publishing and subscribing to domain events.
 *
 * <p>Desktop deployment uses {@link com.catnib.poc.desktop.event.InMemoryEventBus}, while SaaS uses
 * {@link KafkaEventBus}. Both implementations are interchangeable at runtime based on the active
 * Spring profile.
 *
 * <p>Events are protobuf messages defined in the contracts module. Topic names are derived
 * automatically from message class names using {@link EventTopics#topicFor(Class)}.
 *
 * <p>Thread safety: Implementations must be thread-safe for concurrent publish/subscribe calls.
 *
 * @see EventTopics
 */
public interface EventBus {

  /**
   * Publishes a protobuf event to its derived topic.
   *
   * <p>Topic is derived from the event class name: {@code TranslationUnitCreatedEvent} → {@code
   * catnib.events.translation-unit-created}
   *
   * @param event the protobuf event to publish
   */
  <E extends Message> void publish(E event);

  /**
   * Subscribes a handler to receive events of a specific protobuf type.
   *
   * <p>Implementations must support multiple handlers for the same event class. A single publish
   * operation fans out to all registered handlers in the current runtime instance.
   *
   * @param eventClass the protobuf message class to subscribe to
   * @param handler the consumer that will process received events
   */
  <E extends Message> void subscribe(Class<E> eventClass, Consumer<E> handler);
}
