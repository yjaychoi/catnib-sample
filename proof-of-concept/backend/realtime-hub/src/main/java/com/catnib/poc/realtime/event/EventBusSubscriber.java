package com.catnib.poc.realtime.event;

import com.catnib.poc.common.authz.ResourceType;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.TenantAwareEventHandler;
import com.catnib.poc.common.event.TenantScopedEventHandler;
import com.catnib.poc.contracts.events.ResourcePermissionsChangedEvent;
import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.catnib.poc.realtime.usecase.CheckResourceAccess;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * <p><strong>Event Delivery Semantics:</strong> Translation-unit fan-out uses bounded retries and
 * terminal dead-letter routing. Delivery remains bounded at-least-once: retries can still produce
 * duplicate client-visible events after ambiguous failures.
 */
@Component
public class EventBusSubscriber {

  private static final Logger log = LoggerFactory.getLogger(EventBusSubscriber.class);

  private final EventBus eventBus;
  private final CheckResourceAccess checkResourceAccess;
  private final TenantAwareEventHandler tenantAwareHandler;
  private final TranslationUnitFanoutDeliveryService fanoutDeliveryService;

  public EventBusSubscriber(
      EventBus eventBus,
      CheckResourceAccess checkResourceAccess,
      TenantAwareEventHandler tenantAwareHandler,
      TranslationUnitFanoutDeliveryService fanoutDeliveryService) {
    this.eventBus = eventBus;
    this.checkResourceAccess = checkResourceAccess;
    this.tenantAwareHandler = tenantAwareHandler;
    this.fanoutDeliveryService = fanoutDeliveryService;
  }

  @PostConstruct
  public void subscribeToEvents() {
    eventBus.subscribe(TranslationUnitCreatedEvent.class, fanoutDeliveryService::deliver);
    eventBus.subscribe(
        ResourcePermissionsChangedEvent.class,
        tenantAwareHandler.wrapWithSystemUser(
            this::handlePermissionsChangedWithContext,
            ResourcePermissionsChangedEvent::getTenantId));
    log.info("EventBusSubscriber initialized - listening for domain events");
  }

  @TenantScopedEventHandler
  private void handlePermissionsChangedWithContext(ResourcePermissionsChangedEvent event) {
    ResourceType resourceType =
        ResourceType.resolve(event.getResourceTypeEnum(), event.getResourceType());
    log.info(
        "Received permission change event for {}/{} (Tenant: {})",
        resourceType.wireValue(),
        event.getResourceId(),
        event.getTenantId());

    if (event.getAffectedUserIdsList().isEmpty()) {
      checkResourceAccess.invalidateAuthzCacheForTenantResource(
          event.getTenantId(), resourceType, event.getResourceId());
    } else {
      // Invalidate specific users
      for (String userId : event.getAffectedUserIdsList()) {
        checkResourceAccess.invalidateAuthzCache(
            event.getTenantId(), userId, resourceType, event.getResourceId());
      }
    }
  }
}
