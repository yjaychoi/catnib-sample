package com.catnib.poc.desktop.event;

import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.event.EventBus;
import com.catnib.poc.platform.event.EventBusSchemaException;
import com.catnib.poc.platform.event.EventTopics;
import com.google.protobuf.Message;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

/**
 * In-memory implementation of {@link EventBus} for desktop deployment.
 *
 * <p>Events are delivered asynchronously to subscribers through a bounded executor. When the queue
 * is saturated, publisher threads apply caller-runs backpressure instead of dropping events.
 * Handler exceptions are logged but do not affect other handlers.
 */
@Service
@Conditional(DesktopCondition.class)
@EnableConfigurationProperties(InMemoryEventBusProperties.class)
public class InMemoryEventBus implements EventBus {

  private static final Logger log = LoggerFactory.getLogger(InMemoryEventBus.class);

  private final Map<Class<?>, List<Consumer<?>>> subscribers = new ConcurrentHashMap<>();
  private final ThreadPoolExecutor executor;
  private final Counter saturationCounter;
  private final InMemoryEventBusProperties properties;

  public InMemoryEventBus(InMemoryEventBusProperties properties, MeterRegistry meterRegistry) {
    this.properties = properties;
    this.saturationCounter =
        Counter.builder("catnib.eventbus.inmemory.saturation-events")
            .description("Count of in-memory EventBus submissions handled with caller-runs")
            .register(meterRegistry);
    this.executor =
        new ThreadPoolExecutor(
            properties.getPoolSize(),
            properties.getPoolSize(),
            30L,
            TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(properties.getQueueCapacity()),
            runnable -> {
              Thread thread = new Thread(runnable, "eventbus-async");
              thread.setDaemon(true);
              return thread;
            },
            (runnable, rejectedExecutor) -> {
              saturationCounter.increment();
              if (!rejectedExecutor.isShutdown()) {
                runnable.run();
              }
            });
    this.executor.allowCoreThreadTimeOut(true);

    meterRegistry.gauge("catnib.eventbus.inmemory.queue-depth", executor, e -> e.getQueue().size());
    meterRegistry.gauge(
        "catnib.eventbus.inmemory.queue-remaining-capacity",
        executor,
        e -> e.getQueue().remainingCapacity());
    meterRegistry.gauge(
        "catnib.eventbus.inmemory.active-threads", executor, ThreadPoolExecutor::getActiveCount);
  }

  @Override
  public <E extends Message> void publish(E event) {
    Objects.requireNonNull(event, "Event cannot be null");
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
      Consumer<E> typedHandler = (Consumer<E>) handler;
      executor.execute(
          () -> {
            try {
              typedHandler.accept(event);
            } catch (Exception e) {
              log.error(
                  "Event handler failed for '{}': {}",
                  event.getClass().getSimpleName(),
                  e.getMessage(),
                  e);
            }
          });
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
      if (!executor.awaitTermination(
          properties.getShutdownTimeout().toMillis(), TimeUnit.MILLISECONDS)) {
        executor.shutdownNow();
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      executor.shutdownNow();
    }
  }
}
