package com.catnib.poc.desktop.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.catnib.poc.platform.event.EventBusSchemaException;
import com.google.protobuf.Message;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class InMemoryEventBusTest {

  @Test
  void publishAndReceive() throws Exception {
    InMemoryEventBus bus = createBus(defaultProperties(), new SimpleMeterRegistry());
    try {
      AtomicReference<TranslationUnitCreatedEvent> received = new AtomicReference<>();
      CountDownLatch latch = new CountDownLatch(1);

      bus.subscribe(
          TranslationUnitCreatedEvent.class,
          event -> {
            received.set(event);
            latch.countDown();
          });

      TranslationUnitCreatedEvent event = event("tm-123", "tu-456", "Hello world", "tenant-123");
      bus.publish(event);

      assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
      assertThat(received.get()).isNotNull();
      assertThat(received.get().getTmId()).isEqualTo("tm-123");
      assertThat(received.get().getSourceSeg()).isEqualTo("Hello world");
    } finally {
      bus.shutdown();
    }
  }

  @Test
  @SuppressWarnings("NullAway")
  void publishShouldThrowNullPointerExceptionWhenEventIsNull() {
    InMemoryEventBus bus = createBus(defaultProperties(), new SimpleMeterRegistry());
    try {
      assertThatThrownBy(() -> bus.publish(null))
          .isInstanceOf(NullPointerException.class)
          .hasMessage("Event cannot be null");
    } finally {
      bus.shutdown();
    }
  }

  @Test
  void publishShouldThrowEventBusSchemaExceptionWhenEventIsNotInitialized() {
    InMemoryEventBus bus = createBus(defaultProperties(), new SimpleMeterRegistry());
    try {
      Message mockEvent = mock(Message.class);
      when(mockEvent.isInitialized()).thenReturn(false);

      assertThatThrownBy(() -> bus.publish(mockEvent))
          .isInstanceOf(EventBusSchemaException.class)
          .hasMessageContaining("has uninitialized required fields");
    } finally {
      bus.shutdown();
    }
  }

  @Test
  void handlerExceptionDoesNotAffectPublisher() {
    InMemoryEventBus bus = createBus(defaultProperties(), new SimpleMeterRegistry());
    try {
      bus.subscribe(
          TranslationUnitCreatedEvent.class,
          event -> {
            throw new RuntimeException("Handler failure");
          });

      TranslationUnitCreatedEvent event = event("tm-123", "tu-456", "Test", "tenant-123");

      org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> bus.publish(event));
    } finally {
      bus.shutdown();
    }
  }

  @Test
  void handlerExceptionDoesNotAffectOtherHandlers() throws Exception {
    InMemoryEventBus bus = createBus(defaultProperties(), new SimpleMeterRegistry());
    try {
      CountDownLatch latch = new CountDownLatch(1);
      AtomicReference<TranslationUnitCreatedEvent> received = new AtomicReference<>();

      bus.subscribe(
          TranslationUnitCreatedEvent.class,
          event -> {
            throw new RuntimeException("Handler 1 failure");
          });

      bus.subscribe(
          TranslationUnitCreatedEvent.class,
          event -> {
            received.set(event);
            latch.countDown();
          });

      bus.publish(event("tm-456", "tu-789", "hello", "tenant-456"));

      assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
      assertThat(received.get()).isNotNull();
      assertThat(received.get().getTmId()).isEqualTo("tm-456");
    } finally {
      bus.shutdown();
    }
  }

  @Test
  void publishReturnsImmediatelyWithSlowHandler() throws Exception {
    InMemoryEventBus bus = createBus(defaultProperties(), new SimpleMeterRegistry());
    try {
      CountDownLatch handlerStarted = new CountDownLatch(1);
      CountDownLatch handlerRelease = new CountDownLatch(1);
      CountDownLatch handlerFinished = new CountDownLatch(1);

      bus.subscribe(
          TranslationUnitCreatedEvent.class,
          event -> {
            handlerStarted.countDown();
            try {
              handlerRelease.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            handlerFinished.countDown();
          });

      long startTime = System.currentTimeMillis();
      bus.publish(event("tm-123", "tu-456", "Test", "tenant-123"));
      long publishDuration = System.currentTimeMillis() - startTime;

      assertThat(publishDuration).isLessThan(100);
      assertThat(handlerStarted.await(1, TimeUnit.SECONDS)).isTrue();
      handlerRelease.countDown();
      assertThat(handlerFinished.await(2, TimeUnit.SECONDS)).isTrue();
    } finally {
      bus.shutdown();
    }
  }

  @Test
  void publishUsesCallerRunsBackpressureWhenQueueSaturated() throws Exception {
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    InMemoryEventBusProperties properties = new InMemoryEventBusProperties();
    properties.setPoolSize(1);
    properties.setQueueCapacity(1);
    InMemoryEventBus bus = createBus(properties, meterRegistry);

    CountDownLatch handlerRelease = new CountDownLatch(1);
    CountDownLatch handlerStarted = new CountDownLatch(3);
    CountDownLatch callerRunsHandlerStarted = new CountDownLatch(1);
    var publishExecutor = Executors.newSingleThreadExecutor();
    try {
      bus.subscribe(
          TranslationUnitCreatedEvent.class,
          event -> {
            handlerStarted.countDown();
            if ("tu-3".equals(event.getTuId())) {
              callerRunsHandlerStarted.countDown();
            }
            try {
              handlerRelease.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          });

      bus.publish(event("tm-1", "tu-1", "a", "tenant-1"));
      bus.publish(event("tm-1", "tu-2", "b", "tenant-1"));

      Future<?> thirdPublish =
          publishExecutor.submit(() -> bus.publish(event("tm-1", "tu-3", "c", "tenant-1")));

      assertThat(callerRunsHandlerStarted.await(1, TimeUnit.SECONDS)).isTrue();
      assertThat(thirdPublish.isDone()).isFalse();

      handlerRelease.countDown();
      thirdPublish.get(2, TimeUnit.SECONDS);
      assertThat(handlerStarted.await(2, TimeUnit.SECONDS)).isTrue();
      assertThat(meterRegistry.counter("catnib.eventbus.inmemory.saturation-events").count())
          .isGreaterThan(0.0d);
    } finally {
      handlerRelease.countDown();
      publishExecutor.shutdownNow();
      bus.shutdown();
      meterRegistry.close();
    }
  }

  private InMemoryEventBus createBus(
      InMemoryEventBusProperties properties, SimpleMeterRegistry meterRegistry) {
    return new InMemoryEventBus(properties, meterRegistry);
  }

  private InMemoryEventBusProperties defaultProperties() {
    InMemoryEventBusProperties properties = new InMemoryEventBusProperties();
    properties.setPoolSize(2);
    properties.setQueueCapacity(128);
    properties.setShutdownTimeout(java.time.Duration.ofSeconds(2));
    return properties;
  }

  private TranslationUnitCreatedEvent event(
      String tmId, String tuId, String sourceSeg, String tenantId) {
    return TranslationUnitCreatedEvent.newBuilder()
        .setTmId(tmId)
        .setTuId(tuId)
        .setSourceLang("en")
        .setSourceSeg(sourceSeg)
        .setTenantId(tenantId)
        .build();
  }
}
