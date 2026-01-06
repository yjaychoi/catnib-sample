package com.catnib.poc.desktop.event;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.event.DomainEvent;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class InMemoryEventBusTest {

  @Test
  void publishAndReceive() throws Exception {
    InMemoryEventBus bus = new InMemoryEventBus();
    AtomicReference<DomainEvent> received = new AtomicReference<>();
    CountDownLatch latch = new CountDownLatch(1);

    bus.subscribe(
        "topic",
        event -> {
          received.set(event);
          latch.countDown();
        });

    DomainEvent event = DomainEvent.of("TestEvent", "123", Map.of("message", "hello-memory"));
    bus.publish("topic", event);

    assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(received.get()).isNotNull();
    assertThat(received.get().eventType()).isEqualTo("TestEvent");
    assertThat(received.get().payload().get("message")).isEqualTo("hello-memory");
  }

  @Test
  void handlerExceptionDoesNotAffectPublisher() throws Exception {
    InMemoryEventBus bus = new InMemoryEventBus();
    AtomicBoolean publisherContinued = new AtomicBoolean(false);

    bus.subscribe(
        "topic",
        event -> {
          throw new RuntimeException("Handler failure");
        });

    // Should not throw - handler runs async
    DomainEvent event = DomainEvent.of("TestEvent", "123", Map.of());
    bus.publish("topic", event);
    publisherContinued.set(true);

    assertThat(publisherContinued.get()).isTrue();
  }

  @Test
  void handlerExceptionDoesNotAffectOtherHandlers() throws Exception {
    InMemoryEventBus bus = new InMemoryEventBus();
    CountDownLatch latch = new CountDownLatch(1);
    AtomicReference<DomainEvent> received = new AtomicReference<>();

    // First handler throws
    bus.subscribe(
        "topic",
        event -> {
          throw new RuntimeException("Handler 1 failure");
        });

    // Second handler should still receive event
    bus.subscribe(
        "topic",
        event -> {
          received.set(event);
          latch.countDown();
        });

    DomainEvent event = DomainEvent.of("TestEvent", "456", Map.of("msg", "hello"));
    bus.publish("topic", event);

    assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(received.get()).isNotNull();
    assertThat(received.get().aggregateId()).isEqualTo("456");
  }

  @Test
  void multipleTopicsDeliverIndependently() throws Exception {
    InMemoryEventBus bus = new InMemoryEventBus();
    CountDownLatch latchA = new CountDownLatch(1);
    CountDownLatch latchB = new CountDownLatch(1);
    AtomicReference<String> receivedA = new AtomicReference<>();
    AtomicReference<String> receivedB = new AtomicReference<>();

    bus.subscribe(
        "topicA",
        event -> {
          receivedA.set(event.eventType());
          latchA.countDown();
        });

    bus.subscribe(
        "topicB",
        event -> {
          receivedB.set(event.eventType());
          latchB.countDown();
        });

    bus.publish("topicA", DomainEvent.of("EventA", "1", Map.of()));
    bus.publish("topicB", DomainEvent.of("EventB", "2", Map.of()));

    assertThat(latchA.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(latchB.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(receivedA.get()).isEqualTo("EventA");
    assertThat(receivedB.get()).isEqualTo("EventB");
  }

  @Test
  void publishReturnsImmediatelyWithSlowHandler() throws Exception {
    InMemoryEventBus bus = new InMemoryEventBus();
    CountDownLatch handlerStarted = new CountDownLatch(1);
    CountDownLatch handlerFinished = new CountDownLatch(1);

    bus.subscribe(
        "topic",
        event -> {
          handlerStarted.countDown();
          try {
            Thread.sleep(500); // Simulate slow handler
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          handlerFinished.countDown();
        });

    DomainEvent event = DomainEvent.of("TestEvent", "123", Map.of());

    long startTime = System.currentTimeMillis();
    bus.publish("topic", event);
    long publishDuration = System.currentTimeMillis() - startTime;

    // Publish should return immediately (well under 500ms)
    assertThat(publishDuration).isLessThan(100);

    // Handler should still complete eventually
    assertThat(handlerStarted.await(1, TimeUnit.SECONDS)).isTrue();
    assertThat(handlerFinished.await(2, TimeUnit.SECONDS)).isTrue();
  }
}
