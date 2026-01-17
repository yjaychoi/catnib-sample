package com.catnib.poc.realtime.event;

import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.catnib.poc.realtime.dto.TranslationUnitCreatedMessage;
import jakarta.annotation.PostConstruct;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/**
 * Subscribes to EventBus events and broadcasts them to WebSocket clients.
 *
 * <p>This component bridges the domain EventBus (protobuf messages from Kafka/in-memory) with STOMP
 * WebSocket messaging (sealed subtypes), enabling real-time updates to connected clients.
 *
 * <p>Event flow:
 *
 * <ol>
 *   <li>Domain service publishes protobuf event to EventBus
 *   <li>This subscriber receives typed protobuf event
 *   <li>Converts to sealed {@link com.catnib.poc.realtime.dto.RealtimeMessage} subtype
 *   <li>Broadcasts via STOMP to subscribed WebSocket clients
 * </ol>
 *
 * <p><strong>Event Delivery Semantics:</strong> All events are currently "best-effort". If fan-out
 * fails (e.g., WebSocket send failure, malformed event), an exception is thrown and logged by the
 * EventBus infrastructure. Clients should refetch data via REST API if they detect staleness.
 *
 * <p>TODO: Implement dead-letter queue for guaranteed delivery of critical events.
 */
@Component
public class EventBusSubscriber {

  private static final Logger log = LoggerFactory.getLogger(EventBusSubscriber.class);

  private final EventBus eventBus;
  private final SimpMessagingTemplate messagingTemplate;

  public EventBusSubscriber(EventBus eventBus, SimpMessagingTemplate messagingTemplate) {
    this.eventBus = eventBus;
    this.messagingTemplate = messagingTemplate;
  }

  @PostConstruct
  public void subscribeToEvents() {
    eventBus.subscribe(TranslationUnitCreatedEvent.class, this::handleTuCreated);
    log.info("EventBusSubscriber initialized - listening for domain events");
  }

  private void handleTuCreated(TranslationUnitCreatedEvent event) {
    try {
      String topic = "/topic/tm/" + event.getTmId();

      TranslationUnitCreatedMessage message =
          new TranslationUnitCreatedMessage(
              Instant.now(),
              event.getTmId(),
              event.getTuId(),
              event.getSourceLang(),
              event.getSourceSeg(),
              event.getVariantsList().stream()
                  .map(
                      v ->
                          new TranslationUnitCreatedMessage.Variant(
                              v.getTargetLang(), v.getTargetSeg()))
                  .toList());

      log.debug("Broadcasting TranslationUnitCreated to {}", topic);
      messagingTemplate.convertAndSend(topic, message);
    } catch (Exception e) {
      // Throw descriptive exception instead of silent logging
      throw new EventBusFanoutException(
          "Failed to fan out TranslationUnitCreatedEvent to WebSocket clients for TM: "
              + event.getTmId(),
          e);
    }
  }
}
