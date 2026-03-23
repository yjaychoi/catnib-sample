package com.catnib.poc.realtime.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.catnib.poc.contracts.events.RealtimeFanoutDeadLetterEvent;
import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.catnib.poc.realtime.dto.RealtimeMessage;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("NullAway.Init")
class TranslationUnitFanoutDeliveryServiceTest {

  @Mock private SimpMessagingTemplate messagingTemplate;
  @Mock private FanoutDeadLetterSink deadLetterSink;

  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private ThreadPoolTaskScheduler retryScheduler;
  private TranslationUnitFanoutDeliveryService service;

  @AfterEach
  void tearDown() {
    if (retryScheduler != null) {
      retryScheduler.shutdown();
    }
    meterRegistry.close();
  }

  @Test
  void retriesTransientFailureThenSucceeds() throws Exception {
    CountDownLatch successLatch = new CountDownLatch(1);
    AtomicInteger attempts = new AtomicInteger();
    doAnswer(
            invocation -> {
              if (attempts.getAndIncrement() == 0) {
                throw new MessagingException("temporary send failure");
              }
              successLatch.countDown();
              return null;
            })
        .when(messagingTemplate)
        .convertAndSend(anyString(), isA(RealtimeMessage.class));

    service =
        new TranslationUnitFanoutDeliveryService(
            messagingTemplate,
            deadLetterSink,
            retryingProperties(),
            retryScheduler(),
            meterRegistry);

    service.deliver(event("tm-1", "tu-1", "hello"));

    assertThat(successLatch.await(2, TimeUnit.SECONDS)).isTrue();
    verify(deadLetterSink, never()).publish(any());
    assertThat(counter("catnib.realtime.fanout.attempts")).isEqualTo(2d);
    assertThat(counter("catnib.realtime.fanout.retries")).isEqualTo(1d);
    assertThat(counter("catnib.realtime.fanout.retry-successes")).isEqualTo(1d);
    assertThat(counter("catnib.realtime.fanout.dead-letter-published")).isEqualTo(0d);
  }

  @Test
  void publishesDeadLetterAfterRetryExhaustion() throws Exception {
    CountDownLatch deadLetterLatch = new CountDownLatch(1);
    doThrow(new MessagingException("persistent send failure"))
        .when(messagingTemplate)
        .convertAndSend(anyString(), isA(RealtimeMessage.class));
    doAnswer(
            invocation -> {
              deadLetterLatch.countDown();
              return null;
            })
        .when(deadLetterSink)
        .publish(any());

    service =
        new TranslationUnitFanoutDeliveryService(
            messagingTemplate,
            deadLetterSink,
            retryingProperties(),
            retryScheduler(),
            meterRegistry);

    service.deliver(event("tm-2", "tu-2", "persistent"));

    assertThat(deadLetterLatch.await(2, TimeUnit.SECONDS)).isTrue();
    ArgumentCaptor<RealtimeFanoutDeadLetterEvent> captor =
        ArgumentCaptor.forClass(RealtimeFanoutDeadLetterEvent.class);
    verify(deadLetterSink).publish(captor.capture());
    assertThat(captor.getValue().getAttemptCount()).isEqualTo(3);
    assertThat(captor.getValue().getFailureClassification()).isEqualTo("SEND_FAILURE");
    assertThat(captor.getValue().getEnvelope().getTranslationUnitCreated().getTmId())
        .isEqualTo("tm-2");
    assertThat(counter("catnib.realtime.fanout.attempts")).isEqualTo(3d);
    assertThat(counter("catnib.realtime.fanout.retries")).isEqualTo(2d);
    assertThat(counter("catnib.realtime.fanout.dead-letter-published")).isEqualTo(1d);
  }

  @Test
  void routesNonRetryableFailuresDirectlyToDeadLetter() throws Exception {
    CountDownLatch deadLetterLatch = new CountDownLatch(1);
    doThrow(new MessageConversionException("conversion failed"))
        .when(messagingTemplate)
        .convertAndSend(anyString(), isA(RealtimeMessage.class));
    doAnswer(
            invocation -> {
              deadLetterLatch.countDown();
              return null;
            })
        .when(deadLetterSink)
        .publish(any());

    service =
        new TranslationUnitFanoutDeliveryService(
            messagingTemplate,
            deadLetterSink,
            retryingProperties(),
            retryScheduler(),
            meterRegistry);

    service.deliver(event("tm-3", "tu-3", "non-retryable"));

    assertThat(deadLetterLatch.await(1, TimeUnit.SECONDS)).isTrue();
    ArgumentCaptor<RealtimeFanoutDeadLetterEvent> captor =
        ArgumentCaptor.forClass(RealtimeFanoutDeadLetterEvent.class);
    verify(deadLetterSink).publish(captor.capture());
    assertThat(captor.getValue().getAttemptCount()).isEqualTo(1);
    assertThat(captor.getValue().getFailureClassification()).isEqualTo("MESSAGE_CONVERSION");
    assertThat(counter("catnib.realtime.fanout.retries")).isEqualTo(0d);
  }

  @Test
  void incrementsDeadLetterFailureMetricWhenSinkWriteFails() throws Exception {
    doThrow(new MessagingException("persistent send failure"))
        .when(messagingTemplate)
        .convertAndSend(anyString(), isA(RealtimeMessage.class));
    doThrow(new IOException("disk full")).when(deadLetterSink).publish(any());

    TranslationUnitFanoutProperties properties = retryingProperties();
    properties.setMaxAttempts(1);
    service =
        new TranslationUnitFanoutDeliveryService(
            messagingTemplate, deadLetterSink, properties, retryScheduler(), meterRegistry);

    assertThatCode(() -> service.deliver(event("tm-4", "tu-4", "failure")))
        .doesNotThrowAnyException();
    assertThat(counter("catnib.realtime.fanout.dead-letter-failures")).isEqualTo(1d);
    assertThat(counter("catnib.realtime.fanout.dead-letter-published")).isEqualTo(0d);
  }

  @Test
  void capacityExhaustionRoutesDirectlyToDeadLetter() throws Exception {
    CountDownLatch deadLetterLatch = new CountDownLatch(1);
    doThrow(new MessagingException("retryable send failure"))
        .when(messagingTemplate)
        .convertAndSend(anyString(), isA(RealtimeMessage.class));
    doAnswer(
            invocation -> {
              deadLetterLatch.countDown();
              return null;
            })
        .when(deadLetterSink)
        .publish(any());

    TranslationUnitFanoutProperties properties = retryingProperties();
    properties.setMaxInflightRetries(0);
    service =
        new TranslationUnitFanoutDeliveryService(
            messagingTemplate, deadLetterSink, properties, retryScheduler(), meterRegistry);

    service.deliver(event("tm-5", "tu-5", "capacity"));

    assertThat(deadLetterLatch.await(1, TimeUnit.SECONDS)).isTrue();
    ArgumentCaptor<RealtimeFanoutDeadLetterEvent> captor =
        ArgumentCaptor.forClass(RealtimeFanoutDeadLetterEvent.class);
    verify(deadLetterSink).publish(captor.capture());
    assertThat(captor.getValue().getAttemptCount()).isEqualTo(1);
    assertThat(captor.getValue().getFailureClassification()).isEqualTo("CAPACITY_EXHAUSTED");
    assertThat(counter("catnib.realtime.fanout.dropped-capacity")).isEqualTo(1d);
    assertThat(counter("catnib.realtime.fanout.retries")).isEqualTo(0d);
  }

  private TranslationUnitFanoutProperties retryingProperties() {
    TranslationUnitFanoutProperties properties = new TranslationUnitFanoutProperties();
    properties.setMaxAttempts(3);
    properties.setInitialBackoff(Duration.ofMillis(10));
    properties.setMaxBackoff(Duration.ofMillis(10));
    properties.setMultiplier(1.0d);
    properties.setMaxInflightRetries(8);
    return properties;
  }

  private TranslationUnitCreatedEvent event(String tmId, String tuId, String sourceSeg) {
    return TranslationUnitCreatedEvent.newBuilder()
        .setTmId(tmId)
        .setTuId(tuId)
        .setSourceLang("en")
        .setSourceSeg(sourceSeg)
        .setTenantId("tenant-1")
        .build();
  }

  private double counter(String name) {
    return meterRegistry.get(name).counter().count();
  }

  private ThreadPoolTaskScheduler retryScheduler() {
    retryScheduler = new ThreadPoolTaskScheduler();
    retryScheduler.setPoolSize(1);
    retryScheduler.setThreadNamePrefix("fanout-delivery-test-");
    retryScheduler.setRemoveOnCancelPolicy(true);
    retryScheduler.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    retryScheduler.initialize();
    return retryScheduler;
  }
}
