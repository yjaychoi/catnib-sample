package com.catnib.poc.desktop.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.catnib.poc.common.event.EventBusSchemaException;
import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.google.protobuf.Message;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class InMemoryEventBusTest {

  @Test
  void publishAndReceive() throws Exception {
    InMemoryEventBus bus = new InMemoryEventBus();
    AtomicReference<TranslationUnitCreatedEvent> received = new AtomicReference<>();
    CountDownLatch latch = new CountDownLatch(1);

    bus.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          received.set(event);
          latch.countDown();
        });

    TranslationUnitCreatedEvent event =
        TranslationUnitCreatedEvent.newBuilder()
            .setTmId("tm-123")
            .setTuId("tu-456")
            .setSourceLang("en")
            .setSourceSeg("Hello world")
            .setTenantId("tenant-123")
            .build();
    bus.publish(event);

    assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(received.get()).isNotNull();
    assertThat(received.get().getTmId()).isEqualTo("tm-123");
    assertThat(received.get().getSourceSeg()).isEqualTo("Hello world");
  }

  @Test
  @SuppressWarnings("NullAway")
  void publishShouldThrowNullPointerExceptionWhenEventIsNull() {
    InMemoryEventBus bus = new InMemoryEventBus();
    assertThatThrownBy(() -> bus.publish(null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("Event cannot be null");
  }

  @Test
  void publishShouldThrowEventBusSchemaExceptionWhenEventIsNotInitialized() {
    InMemoryEventBus bus = new InMemoryEventBus();
    Message mockEvent = mock(Message.class);
    when(mockEvent.isInitialized()).thenReturn(false);

    assertThatThrownBy(() -> bus.publish(mockEvent))
        .isInstanceOf(EventBusSchemaException.class)
        .hasMessageContaining("has uninitialized required fields");
  }

  @Test
  void handlerExceptionDoesNotAffectPublisher() throws Exception {
    InMemoryEventBus bus = new InMemoryEventBus();

    bus.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          throw new RuntimeException("Handler failure");
        });

    // Should not throw - handler runs async
    TranslationUnitCreatedEvent event =
        TranslationUnitCreatedEvent.newBuilder()
            .setTmId("tm-123")
            .setTuId("tu-456")
            .setSourceLang("en")
            .setSourceSeg("Test")
            .setTenantId("tenant-123")
            .build();

    // Using assertDoesNotThrow to verify execution continues
    org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> bus.publish(event));
  }

  @Test
  void handlerExceptionDoesNotAffectOtherHandlers() throws Exception {
    InMemoryEventBus bus = new InMemoryEventBus();
    CountDownLatch latch = new CountDownLatch(1);
    AtomicReference<TranslationUnitCreatedEvent> received = new AtomicReference<>();

    // First handler throws
    bus.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          throw new RuntimeException("Handler 1 failure");
        });

    // Second handler should still receive event
    bus.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          received.set(event);
          latch.countDown();
        });

    TranslationUnitCreatedEvent event =
        TranslationUnitCreatedEvent.newBuilder()
            .setTmId("tm-456")
            .setTuId("tu-789")
            .setSourceLang("en")
            .setSourceSeg("hello")
            .setTenantId("tenant-456")
            .build();
    bus.publish(event);

    assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(received.get()).isNotNull();
    assertThat(received.get().getTmId()).isEqualTo("tm-456");
  }

  @Test
  void publishReturnsImmediatelyWithSlowHandler() throws Exception {
    InMemoryEventBus bus = new InMemoryEventBus();
    CountDownLatch handlerStarted = new CountDownLatch(1);
    CountDownLatch handlerFinished = new CountDownLatch(1);

    bus.subscribe(
        TranslationUnitCreatedEvent.class,
        event -> {
          handlerStarted.countDown();
          try {
            Thread.sleep(500); // Simulate slow handler
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          handlerFinished.countDown();
        });

    TranslationUnitCreatedEvent event =
        TranslationUnitCreatedEvent.newBuilder()
            .setTmId("tm-123")
            .setTuId("tu-456")
            .setSourceLang("en")
            .setSourceSeg("Test")
            .setTenantId("tenant-123")
            .build();

    long startTime = System.currentTimeMillis();
    bus.publish(event);
    long publishDuration = System.currentTimeMillis() - startTime;

    // Publish should return immediately (well under 500ms)
    assertThat(publishDuration).isLessThan(100);

    // Handler should still complete eventually
    assertThat(handlerStarted.await(1, TimeUnit.SECONDS)).isTrue();
    assertThat(handlerFinished.await(2, TimeUnit.SECONDS)).isTrue();
  }
}
