package com.catnib.poc.platform.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.util.JsonFormat;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

@SuppressWarnings("NullAway.Init")
class KafkaEventBusPublishTest {

  @SuppressWarnings("unchecked")
  private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);

  @SuppressWarnings("unchecked")
  private final ConsumerFactory<String, String> consumerFactory = mock(ConsumerFactory.class);

  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private final KafkaEventBusProperties properties = new KafkaEventBusProperties();

  private final KafkaEventBus eventBus =
      new KafkaEventBus(kafkaTemplate, consumerFactory, "test-group", properties, meterRegistry);

  @AfterEach
  void tearDown() {
    meterRegistry.close();
  }

  @Test
  void publishWaitsForBrokerAcknowledgementAndCountsSuccess() throws Exception {
    CompletableFuture<SendResult<String, String>> sendFuture = new CompletableFuture<>();
    CountDownLatch sendInvoked = new CountDownLatch(1);
    AtomicReference<Throwable> failure = new AtomicReference<>();
    CountDownLatch publishFinished = new CountDownLatch(1);

    doAnswer(
            invocation -> {
              sendInvoked.countDown();
              return sendFuture;
            })
        .when(kafkaTemplate)
        .send(anyString(), anyString());

    Thread publisher =
        new Thread(
            () -> {
              try {
                eventBus.publish(event());
              } catch (Throwable throwable) {
                failure.set(throwable);
              } finally {
                publishFinished.countDown();
              }
            },
            "kafka-publish-success");
    publisher.start();

    assertThat(sendInvoked.await(1, TimeUnit.SECONDS)).isTrue();
    assertThat(publishFinished.await(150, TimeUnit.MILLISECONDS)).isFalse();

    sendFuture.complete(null);

    assertThat(publishFinished.await(1, TimeUnit.SECONDS)).isTrue();
    assertThat(failure.get()).isNull();
    assertThat(counter("catnib.eventbus.kafka.publish-successes")).isEqualTo(1d);
    assertThat(counter("catnib.eventbus.kafka.publish-failures")).isEqualTo(0d);
    assertThat(meterRegistry.get("catnib.eventbus.kafka.publish-latency").timer().count())
        .isEqualTo(1L);
  }

  @Test
  void producerFailureThrowsTypedExceptionAndCountsFailure() {
    CompletableFuture<SendResult<String, String>> sendFuture = new CompletableFuture<>();
    sendFuture.completeExceptionally(new IllegalStateException("broker unavailable"));
    when(kafkaTemplate.send(anyString(), anyString())).thenReturn(sendFuture);

    assertThatThrownBy(() -> eventBus.publish(event()))
        .isInstanceOf(EventBusPublishException.class)
        .hasMessageContaining("Kafka broker rejected the event publish")
        .hasMessageContaining("TranslationUnitCreatedEvent")
        .hasMessageContaining("catnib.events.translation-unit-created")
        .hasMessageContaining("broker unavailable");

    assertThat(counter("catnib.eventbus.kafka.publish-successes")).isEqualTo(0d);
    assertThat(counter("catnib.eventbus.kafka.publish-failures")).isEqualTo(1d);
    assertThat(meterRegistry.get("catnib.eventbus.kafka.publish-latency").timer().count())
        .isEqualTo(1L);
  }

  @Test
  void interruptedPublishRestoresInterruptFlagAndThrowsTypedException() throws Exception {
    CompletableFuture<SendResult<String, String>> sendFuture = new CompletableFuture<>();
    CountDownLatch sendInvoked = new CountDownLatch(1);
    AtomicReference<Throwable> failure = new AtomicReference<>();
    AtomicBoolean interruptRestored = new AtomicBoolean(false);
    CountDownLatch publishFinished = new CountDownLatch(1);

    doAnswer(
            invocation -> {
              sendInvoked.countDown();
              return sendFuture;
            })
        .when(kafkaTemplate)
        .send(anyString(), anyString());

    Thread publisher =
        new Thread(
            () -> {
              try {
                eventBus.publish(event());
              } catch (Throwable throwable) {
                failure.set(throwable);
                interruptRestored.set(Thread.currentThread().isInterrupted());
              } finally {
                publishFinished.countDown();
              }
            },
            "kafka-publish-interrupt");
    publisher.start();

    assertThat(sendInvoked.await(1, TimeUnit.SECONDS)).isTrue();
    publisher.interrupt();

    assertThat(publishFinished.await(1, TimeUnit.SECONDS)).isTrue();
    assertThat(failure.get()).isInstanceOf(EventBusPublishException.class);
    assertThat(interruptRestored.get()).isTrue();
    assertThat(counter("catnib.eventbus.kafka.publish-successes")).isEqualTo(0d);
    assertThat(counter("catnib.eventbus.kafka.publish-failures")).isEqualTo(1d);
  }

  @Test
  void serializationFailureThrowsTypedExceptionAndCountsFailure() throws Exception {
    JsonFormat.Printer jsonPrinter = mock(JsonFormat.Printer.class);
    when(jsonPrinter.print(any(Message.class)))
        .thenThrow(new InvalidProtocolBufferException("serialization failed"));
    ReflectionTestUtils.setField(eventBus, "jsonPrinter", jsonPrinter);

    assertThatThrownBy(() -> eventBus.publish(event()))
        .isInstanceOf(EventBusPublishException.class)
        .hasMessageContaining("Failed to publish event")
        .hasMessageContaining("serialization failed");

    assertThat(counter("catnib.eventbus.kafka.publish-successes")).isEqualTo(0d);
    assertThat(counter("catnib.eventbus.kafka.publish-failures")).isEqualTo(1d);
  }

  private TranslationUnitCreatedEvent event() {
    return TranslationUnitCreatedEvent.newBuilder()
        .setTmId("tm-1")
        .setTuId("tu-1")
        .setSourceLang("en")
        .setSourceSeg("hello")
        .setTenantId("tenant-1")
        .build();
  }

  private double counter(String name) {
    return meterRegistry.get(name).counter().count();
  }
}
