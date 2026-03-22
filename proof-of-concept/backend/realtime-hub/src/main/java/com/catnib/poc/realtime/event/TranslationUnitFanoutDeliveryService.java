package com.catnib.poc.realtime.event;

import com.catnib.poc.common.authz.ResourceType;
import com.catnib.poc.contracts.events.RealtimeEnvelope;
import com.catnib.poc.contracts.events.RealtimeEventType;
import com.catnib.poc.contracts.events.RealtimeFanoutDeadLetterEvent;
import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.catnib.poc.contracts.events.TranslationUnitCreatedRealtimePayload;
import com.catnib.poc.realtime.dto.RealtimeMessage;
import com.catnib.poc.realtime.dto.TranslationUnitCreatedPayload;
import com.google.protobuf.util.Timestamps;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

/** Delivers translation-unit fan-out with bounded retries and terminal dead-letter routing. */
@Service
@EnableConfigurationProperties(TranslationUnitFanoutProperties.class)
public class TranslationUnitFanoutDeliveryService {

  private static final Logger log =
      LoggerFactory.getLogger(TranslationUnitFanoutDeliveryService.class);

  private final SimpMessagingTemplate messagingTemplate;
  private final FanoutDeadLetterSink deadLetterSink;
  private final TranslationUnitFanoutProperties properties;
  private final Counter attemptsCounter;
  private final Counter retriesCounter;
  private final Counter retrySuccessesCounter;
  private final Counter deadLetterPublishedCounter;
  private final Counter deadLetterFailuresCounter;
  private final Counter droppedCapacityCounter;
  private final ScheduledThreadPoolExecutor retryScheduler;
  private final AtomicInteger inflightRetries = new AtomicInteger();
  private final String hubInstanceId;

  public TranslationUnitFanoutDeliveryService(
      SimpMessagingTemplate messagingTemplate,
      FanoutDeadLetterSink deadLetterSink,
      TranslationUnitFanoutProperties properties,
      MeterRegistry meterRegistry) {
    this.messagingTemplate = messagingTemplate;
    this.deadLetterSink = deadLetterSink;
    this.properties = properties;
    this.attemptsCounter =
        Counter.builder("catnib.realtime.fanout.attempts")
            .description("Count of realtime translation-unit fan-out send attempts")
            .register(meterRegistry);
    this.retriesCounter =
        Counter.builder("catnib.realtime.fanout.retries")
            .description("Count of scheduled realtime translation-unit fan-out retries")
            .register(meterRegistry);
    this.retrySuccessesCounter =
        Counter.builder("catnib.realtime.fanout.retry-successes")
            .description("Count of translation-unit fan-out deliveries that succeeded after retry")
            .register(meterRegistry);
    this.deadLetterPublishedCounter =
        Counter.builder("catnib.realtime.fanout.dead-letter-published")
            .description(
                "Count of terminal translation-unit fan-out failures routed to dead-letter")
            .register(meterRegistry);
    this.deadLetterFailuresCounter =
        Counter.builder("catnib.realtime.fanout.dead-letter-failures")
            .description("Count of dead-letter sink publish/write failures")
            .register(meterRegistry);
    this.droppedCapacityCounter =
        Counter.builder("catnib.realtime.fanout.dropped-capacity")
            .description("Count of fan-out retries skipped because retry capacity was exhausted")
            .register(meterRegistry);
    this.retryScheduler =
        new ScheduledThreadPoolExecutor(
            2,
            runnable -> {
              Thread thread = new Thread(runnable, "realtime-fanout-retry");
              thread.setDaemon(true);
              return thread;
            });
    this.retryScheduler.setRemoveOnCancelPolicy(true);
    this.retryScheduler.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    this.hubInstanceId = resolveHubInstanceId();
    log.info(
        "Realtime fan-out durability enabled={} maxAttempts={} dlqEnabled={} maxInflightRetries={} hubInstanceId={}",
        properties.isEnabled(),
        properties.getMaxAttempts(),
        properties.isDlqEnabled(),
        properties.getMaxInflightRetries(),
        hubInstanceId);
  }

  /**
   * Attempts fan-out for a translation-unit event using bounded at-least-once delivery semantics.
   */
  public void deliver(TranslationUnitCreatedEvent event) {
    String destination = destinationFor(event);
    TranslationUnitFanoutDelivery delivery;
    try {
      delivery = new TranslationUnitFanoutDelivery(event, destination, mapMessage(event));
    } catch (RuntimeException ex) {
      handleMappingFailure(event, destination, ex);
      return;
    }

    if (!properties.isEnabled()) {
      sendBestEffort(delivery);
      return;
    }
    attemptDelivery(delivery, 1, null);
  }

  @PreDestroy
  void shutdown() {
    retryScheduler.shutdown();
    try {
      if (!retryScheduler.awaitTermination(5, TimeUnit.SECONDS)) {
        retryScheduler.shutdownNow();
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      retryScheduler.shutdownNow();
    }
  }

  private void sendBestEffort(TranslationUnitFanoutDelivery delivery) {
    attemptsCounter.increment();
    try {
      messagingTemplate.convertAndSend(delivery.destination(), delivery.message());
    } catch (RuntimeException ex) {
      log.warn(
          "Realtime fan-out failed in best-effort mode for destination={} tmId={} tuId={}: {}",
          delivery.destination(),
          delivery.event().getTmId(),
          delivery.event().getTuId(),
          sanitizeFailureMessage(ex),
          ex);
    }
  }

  private void handleMappingFailure(
      TranslationUnitCreatedEvent event, String destination, RuntimeException ex) {
    String failureMessage = sanitizeFailureMessage(ex);
    if (!properties.isEnabled()) {
      log.warn(
          "Realtime fan-out mapping failed in best-effort mode for destination={} tmId={} tuId={}: {}",
          destination,
          event.getTmId(),
          event.getTuId(),
          failureMessage,
          ex);
      return;
    }
    routeToDeadLetter(
        event,
        destination,
        0,
        FailureClassification.PAYLOAD_MAPPING,
        failureMessage,
        Instant.now(),
        Instant.now());
  }

  private void attemptDelivery(
      TranslationUnitFanoutDelivery delivery, int attempt, @Nullable Instant firstFailureAt) {
    attemptsCounter.increment();
    try {
      messagingTemplate.convertAndSend(delivery.destination(), delivery.message());
      if (attempt > 1) {
        retrySuccessesCounter.increment();
        log.info(
            "Realtime fan-out retry succeeded for destination={} tmId={} tuId={} on attempt {}/{}",
            delivery.destination(),
            delivery.event().getTmId(),
            delivery.event().getTuId(),
            attempt,
            properties.getMaxAttempts());
      }
    } catch (RuntimeException ex) {
      FailureClassification classification = classifyFailure(ex);
      Instant failureAt = Instant.now();
      Instant firstObservedFailure = firstFailureAt == null ? failureAt : firstFailureAt;
      String failureMessage = sanitizeFailureMessage(ex);
      if (!classification.retryable() || attempt >= properties.getMaxAttempts()) {
        routeToDeadLetter(
            delivery.event(),
            delivery.destination(),
            attempt,
            classification,
            failureMessage,
            firstObservedFailure,
            failureAt);
        return;
      }
      scheduleRetry(delivery, attempt + 1, firstObservedFailure, classification, failureMessage);
    }
  }

  private void scheduleRetry(
      TranslationUnitFanoutDelivery delivery,
      int nextAttempt,
      Instant firstFailureAt,
      FailureClassification classification,
      String failureMessage) {
    if (!tryReserveRetrySlot()) {
      droppedCapacityCounter.increment();
      routeToDeadLetter(
          delivery.event(),
          delivery.destination(),
          nextAttempt - 1,
          FailureClassification.CAPACITY_EXHAUSTED,
          "Retry capacity exhausted after " + (nextAttempt - 1) + " attempt(s)",
          firstFailureAt,
          Instant.now());
      return;
    }

    DurationWithMillis delay = backoffForAttempt(nextAttempt);
    retriesCounter.increment();
    log.warn(
        "Scheduling realtime fan-out retry for destination={} tmId={} tuId={} attempt {}/{} in {}ms (classification={}, reason={})",
        delivery.destination(),
        delivery.event().getTmId(),
        delivery.event().getTuId(),
        nextAttempt,
        properties.getMaxAttempts(),
        delay.millis(),
        classification.name(),
        failureMessage);
    try {
      @SuppressWarnings("unused")
      var scheduledRetry =
          retryScheduler.schedule(
              () -> {
                inflightRetries.decrementAndGet();
                attemptDelivery(delivery, nextAttempt, firstFailureAt);
              },
              delay.millis(),
              TimeUnit.MILLISECONDS);
    } catch (RejectedExecutionException ex) {
      inflightRetries.decrementAndGet();
      droppedCapacityCounter.increment();
      routeToDeadLetter(
          delivery.event(),
          delivery.destination(),
          nextAttempt - 1,
          FailureClassification.CAPACITY_EXHAUSTED,
          "Retry scheduler rejected task: " + sanitizeFailureMessage(ex),
          firstFailureAt,
          Instant.now());
    }
  }

  private boolean tryReserveRetrySlot() {
    while (true) {
      int current = inflightRetries.get();
      if (current >= properties.getMaxInflightRetries()) {
        return false;
      }
      if (inflightRetries.compareAndSet(current, current + 1)) {
        return true;
      }
    }
  }

  private void routeToDeadLetter(
      TranslationUnitCreatedEvent event,
      String destination,
      int attemptCount,
      FailureClassification classification,
      String failureMessage,
      Instant firstFailureAt,
      Instant lastFailureAt) {
    if (!properties.isDlqEnabled()) {
      log.error(
          "Dropping realtime fan-out failure with dead-letter sink disabled for destination={} tmId={} tuId={} attempts={} classification={} reason={}",
          destination,
          event.getTmId(),
          event.getTuId(),
          attemptCount,
          classification.name(),
          failureMessage);
      return;
    }

    RealtimeFanoutDeadLetterEvent deadLetterEvent =
        RealtimeFanoutDeadLetterEvent.newBuilder()
            .setEnvelope(toRealtimeEnvelope(event))
            .setDestination(destination)
            .setAttemptCount(attemptCount)
            .setFailureClassification(classification.name())
            .setFailureMessage(failureMessage)
            .setFirstFailureAt(Timestamps.fromMillis(firstFailureAt.toEpochMilli()))
            .setLastFailureAt(Timestamps.fromMillis(lastFailureAt.toEpochMilli()))
            .setHubInstanceId(hubInstanceId)
            .build();
    try {
      deadLetterSink.publish(deadLetterEvent);
      deadLetterPublishedCounter.increment();
      log.error(
          "Routed realtime fan-out failure to dead-letter sink for destination={} tmId={} tuId={} attempts={} classification={} reason={}",
          destination,
          event.getTmId(),
          event.getTuId(),
          attemptCount,
          classification.name(),
          failureMessage);
    } catch (Exception ex) {
      deadLetterFailuresCounter.increment();
      log.error(
          "Failed to write realtime fan-out dead-letter record for destination={} tmId={} tuId={} attempts={} classification={} reason={}",
          destination,
          event.getTmId(),
          event.getTuId(),
          attemptCount,
          classification.name(),
          failureMessage,
          ex);
    }
  }

  private RealtimeMessage mapMessage(TranslationUnitCreatedEvent event) {
    return new RealtimeMessage(
        com.catnib.poc.realtime.dto.RealtimeEventType.TRANSLATION_UNIT_CREATED,
        Instant.now(),
        ResourceType.TRANSLATION_MEMORY,
        event.getTmId(),
        new TranslationUnitCreatedPayload(
            event.getTmId(),
            event.getTuId(),
            event.getSourceLang(),
            event.getSourceSeg(),
            event.getVariantsList().stream()
                .map(
                    v ->
                        new TranslationUnitCreatedPayload.Variant(
                            v.getTargetLang(), v.getTargetSeg()))
                .toList()));
  }

  private String destinationFor(TranslationUnitCreatedEvent event) {
    return "/topic/tm/" + event.getTmId();
  }

  private DurationWithMillis backoffForAttempt(int attempt) {
    double exponent = Math.max(0d, attempt - 2d);
    double rawMillis =
        properties.getInitialBackoff().toMillis() * Math.pow(properties.getMultiplier(), exponent);
    long cappedMillis = Math.min(Math.round(rawMillis), properties.getMaxBackoff().toMillis());
    return new DurationWithMillis(Math.max(0L, cappedMillis));
  }

  private FailureClassification classifyFailure(RuntimeException ex) {
    if (ex instanceof MessageConversionException) {
      return FailureClassification.MESSAGE_CONVERSION;
    }
    if (ex instanceof IllegalArgumentException) {
      return FailureClassification.INVALID_DESTINATION;
    }
    if (ex instanceof MessagingException) {
      return FailureClassification.SEND_FAILURE;
    }
    return FailureClassification.SEND_FAILURE;
  }

  private static String sanitizeFailureMessage(Throwable throwable) {
    String message = throwable.getMessage();
    String sanitized =
        (message == null || message.isBlank()) ? throwable.getClass().getSimpleName() : message;
    sanitized = sanitized.replace('\n', ' ').replace('\r', ' ').trim();
    return sanitized.length() <= 512 ? sanitized : sanitized.substring(0, 512);
  }

  private static String resolveHubInstanceId() {
    String hostname = System.getenv("HOSTNAME");
    if (hostname != null && !hostname.isBlank()) {
      return hostname;
    }
    return "realtime-hub-" + UUID.randomUUID().toString().substring(0, 8);
  }

  private record TranslationUnitFanoutDelivery(
      TranslationUnitCreatedEvent event, String destination, RealtimeMessage message) {}

  private record DurationWithMillis(long millis) {}

  private enum FailureClassification {
    PAYLOAD_MAPPING(false),
    MESSAGE_CONVERSION(false),
    INVALID_DESTINATION(false),
    SEND_FAILURE(true),
    CAPACITY_EXHAUSTED(false);

    private final boolean retryable;

    FailureClassification(boolean retryable) {
      this.retryable = retryable;
    }

    boolean retryable() {
      return retryable;
    }
  }

  private RealtimeEnvelope toRealtimeEnvelope(TranslationUnitCreatedEvent event) {
    return RealtimeEnvelope.newBuilder()
        .setTimestamp(Timestamps.fromMillis(Instant.now().toEpochMilli()))
        .setResourceType(ResourceType.TRANSLATION_MEMORY.toProto())
        .setResourceId(event.getTmId())
        .setEventType(RealtimeEventType.TRANSLATION_UNIT_CREATED)
        .setTranslationUnitCreated(
            TranslationUnitCreatedRealtimePayload.newBuilder()
                .setTmId(event.getTmId())
                .setTuId(event.getTuId())
                .setSourceLang(event.getSourceLang())
                .setSourceSeg(event.getSourceSeg())
                .addAllVariants(
                    event.getVariantsList().stream()
                        .map(
                            variant ->
                                TranslationUnitCreatedRealtimePayload.Variant.newBuilder()
                                    .setTargetLang(variant.getTargetLang())
                                    .setTargetSeg(variant.getTargetSeg())
                                    .build())
                        .toList())
                .build())
        .build();
  }
}
