package com.catnib.poc.realtime.event;

import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.TenantAwareEventHandler;
import com.catnib.poc.common.event.TenantScopedEventHandler;
import com.catnib.poc.contracts.events.ResourcePermissionsChangedEvent;
import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.catnib.poc.realtime.dto.TranslationUnitCreatedMessage;
import com.catnib.poc.realtime.usecase.CheckResourceAccess;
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
 * <p>Also handles cache invalidation events to ensure authorization decisions remain fresh.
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
  private final CheckResourceAccess checkResourceAccess;
  private final TenantAwareEventHandler tenantAwareHandler;

  public EventBusSubscriber(
      EventBus eventBus,
      SimpMessagingTemplate messagingTemplate,
      CheckResourceAccess checkResourceAccess,
      TenantAwareEventHandler tenantAwareHandler) {
    this.eventBus = eventBus;
    this.messagingTemplate = messagingTemplate;
    this.checkResourceAccess = checkResourceAccess;
    this.tenantAwareHandler = tenantAwareHandler;
  }

  @PostConstruct
  public void subscribeToEvents() {
    eventBus.subscribe(TranslationUnitCreatedEvent.class, this::handleTuCreated);
    eventBus.subscribe(
        ResourcePermissionsChangedEvent.class,
        tenantAwareHandler.wrapWithSystemUser(
            this::handlePermissionsChangedWithContext,
            ResourcePermissionsChangedEvent::getTenantId));
    log.info("EventBusSubscriber initialized - listening for domain events");
  }

  @TenantScopedEventHandler
  private void handlePermissionsChangedWithContext(ResourcePermissionsChangedEvent event) {
    log.info(
        "Received permission change event for {}/{} (Tenant: {})",
        event.getResourceType(),
        event.getResourceId(),
        event.getTenantId());

    if (event.getAffectedUserIdsList().isEmpty()) {
      // Invalidate for all users in the tenant
      log.warn(
          "Received invalidation for ALL users of {}/{}. Full cache invalidation not yet implemented; entries will expire naturally.",
          event.getResourceType(),
          event.getResourceId());
    } else {
      // Invalidate specific users
      for (String userId : event.getAffectedUserIdsList()) {
        checkResourceAccess.invalidateAuthzCache(
            event.getTenantId(), userId, event.getResourceType(), event.getResourceId());
      }
    }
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
