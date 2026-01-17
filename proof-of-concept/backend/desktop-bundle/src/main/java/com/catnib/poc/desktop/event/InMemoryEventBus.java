package com.catnib.poc.desktop.event;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.EventBusSchemaException;
import com.catnib.poc.common.event.EventTopics;
import com.google.protobuf.Message;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

/**
 * In-memory implementation of {@link EventBus} for desktop deployment.
 *
 * <p>Events are delivered asynchronously to all subscribers via a fixed thread pool. This aligns
 * with the asynchronous behavior of the Kafka-backed implementation used in SaaS mode. Handler
 * exceptions are logged but do not affect the publisher or other handlers.
 *
 * <p>This implementation is thread-safe for concurrent publish/subscribe operations.
 */
@Service
@Conditional(DesktopCondition.class)
public class InMemoryEventBus implements EventBus {

  private static final Logger log = LoggerFactory.getLogger(InMemoryEventBus.class);

  private final Map<Class<?>, List<Consumer<?>>> subscribers = new ConcurrentHashMap<>();

  // Fixed pool: 4 threads should suffice for single-user desktop;
  // prevents runaway thread creation
  private final ExecutorService executor =
      Executors.newFixedThreadPool(
          4,
          r -> {
            Thread t = new Thread(r, "eventbus-async");
            t.setDaemon(true); // Don't block JVM shutdown
            return t;
          });

  @Override
  public <E extends Message> void publish(E event) {
    Objects.requireNonNull(event, "Event cannot be null");

    // Validate that event is a valid protobuf message
    if (!event.isInitialized()) {
      throw new EventBusSchemaException(
          String.format(
              "Invalid protobuf message: %s has uninitialized required fields",
              event.getClass().getSimpleName()));
    }

    String topic = EventTopics.topicFor(event.getClass());
    List<Consumer<?>> handlers = subscribers.get(event.getClass());
    if (handlers == null || handlers.isEmpty()) {
      log.debug("No subscribers for {} (topic: {})", event.getClass().getSimpleName(), topic);
      return;
    }
    for (Consumer<?> handler : handlers) {
      @SuppressWarnings("unchecked")
      Consumer<E> typed = (Consumer<E>) handler;
      var unused =
          CompletableFuture.runAsync(
              () -> {
                try {
                  typed.accept(event);
                } catch (Exception e) {
                  log.error(
                      "Event handler failed for '{}': {}",
                      event.getClass().getSimpleName(),
                      e.getMessage(),
                      e);
                }
              },
              executor);
    }
    log.debug("Published {} to {} handler(s)", event.getClass().getSimpleName(), handlers.size());
  }

  @Override
  public <E extends Message> void subscribe(Class<E> eventClass, Consumer<E> handler) {
    subscribers.computeIfAbsent(eventClass, key -> new CopyOnWriteArrayList<>()).add(handler);
    log.info("Subscribed to {}", eventClass.getSimpleName());
  }

  @PreDestroy
  void shutdown() {
    executor.shutdown();
    try {
      if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
        executor.shutdownNow();
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      executor.shutdownNow();
    }
  }
}
