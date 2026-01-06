package com.catnib.poc.desktop.event;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.event.DomainEvent;
import com.catnib.poc.common.event.EventBus;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.Map;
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
 * with the asynchronous behavior of {@link com.catnib.poc.common.event.KafkaEventBus} used in SaaS
 * mode. Handler exceptions are logged but do not affect the publisher or other handlers.
 *
 * <p>This implementation is thread-safe for concurrent publish/subscribe operations.
 */
@Service
@Conditional(DesktopCondition.class)
public class InMemoryEventBus implements EventBus {

  private static final Logger log = LoggerFactory.getLogger(InMemoryEventBus.class);

  private final Map<String, List<Consumer<DomainEvent>>> subscribers = new ConcurrentHashMap<>();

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
  public void publish(String topic, DomainEvent event) {
    for (Consumer<DomainEvent> handler : subscribers.getOrDefault(topic, List.of())) {
      CompletableFuture.runAsync(
          () -> {
            try {
              handler.accept(event);
            } catch (Exception e) {
              log.error(
                  "Event handler failed for topic '{}', event '{}': {}",
                  topic,
                  event.eventType(),
                  e.getMessage(),
                  e);
            }
          },
          executor);
    }
  }

  @Override
  public void subscribe(String topic, Consumer<DomainEvent> handler) {
    subscribers.computeIfAbsent(topic, key -> new CopyOnWriteArrayList<>()).add(handler);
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
