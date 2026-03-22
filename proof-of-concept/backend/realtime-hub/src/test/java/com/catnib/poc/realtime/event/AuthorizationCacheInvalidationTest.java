package com.catnib.poc.realtime.event;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.common.authz.ResourceType;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.TenantAwareEventHandler;
import com.catnib.poc.contracts.events.ResourcePermissionsChangedEvent;
import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.catnib.poc.realtime.usecase.CheckResourceAccess;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("NullAway.Init")
class AuthorizationCacheInvalidationTest {

  @Mock private EventBus eventBus;
  @Mock private CheckResourceAccess checkResourceAccess;
  @Mock private TenantAwareEventHandler tenantAwareEventHandler;
  @Mock private TranslationUnitFanoutDeliveryService fanoutDeliveryService;

  private EventBusSubscriber subscriber;

  @BeforeEach
  void setUp() {
    when(tenantAwareEventHandler.wrapWithSystemUser(any(), any()))
        .thenAnswer(invocation -> invocation.getArgument(0));
    subscriber =
        new EventBusSubscriber(
            eventBus, checkResourceAccess, tenantAwareEventHandler, fanoutDeliveryService);
    // Initialize subscriptions
    subscriber.subscribeToEvents();
  }

  @Test
  @SuppressWarnings("unchecked")
  void shouldDelegateTranslationUnitFanoutToDeliveryService() {
    TranslationUnitCreatedEvent event =
        TranslationUnitCreatedEvent.newBuilder()
            .setTmId("tm-1")
            .setTuId("tu-1")
            .setSourceLang("en")
            .setSourceSeg("hello")
            .setTenantId("tenant-1")
            .build();

    ArgumentCaptor<Consumer<TranslationUnitCreatedEvent>> captor =
        ArgumentCaptor.forClass(Consumer.class);
    verify(eventBus).subscribe(eq(TranslationUnitCreatedEvent.class), captor.capture());

    captor.getValue().accept(event);

    verify(fanoutDeliveryService).deliver(event);
  }

  @Test
  @SuppressWarnings("unchecked")
  void shouldInvalidateCacheForSpecificUsers() {
    // Given
    String tenantId = "tenant-1";
    ResourceType resourceType = ResourceType.TRANSLATION_MEMORY;
    String resourceId = "tm-1";
    String userId1 = "user-1";
    String userId2 = "user-2";

    ResourcePermissionsChangedEvent event =
        ResourcePermissionsChangedEvent.newBuilder()
            .setTenantId(tenantId)
            .setResourceType(resourceType.wireValue())
            .setResourceId(resourceId)
            .addAffectedUserIds(userId1)
            .addAffectedUserIds(userId2)
            .setResourceTypeEnum(resourceType.toProto())
            .setReason("Access revoked")
            .build();

    // Capture the consumer registered with the event bus
    ArgumentCaptor<Consumer<ResourcePermissionsChangedEvent>> captor =
        ArgumentCaptor.forClass(Consumer.class);
    verify(eventBus).subscribe(eq(ResourcePermissionsChangedEvent.class), captor.capture());

    Consumer<ResourcePermissionsChangedEvent> handler = captor.getValue();

    // When
    handler.accept(event);

    // Then
    verify(checkResourceAccess).invalidateAuthzCache(tenantId, userId1, resourceType, resourceId);
    verify(checkResourceAccess).invalidateAuthzCache(tenantId, userId2, resourceType, resourceId);
  }

  @Test
  @SuppressWarnings("unchecked")
  void shouldInvalidateCacheForEntireTenantWhenAffectedUserListEmpty() {
    String tenantId = "tenant-1";
    ResourceType resourceType = ResourceType.TRANSLATION_MEMORY;
    String resourceId = "tm-1";

    ResourcePermissionsChangedEvent event =
        ResourcePermissionsChangedEvent.newBuilder()
            .setTenantId(tenantId)
            .setResourceType(resourceType.wireValue())
            .setResourceId(resourceId)
            .setResourceTypeEnum(resourceType.toProto())
            .setReason("TM deleted")
            .build();

    ArgumentCaptor<Consumer<ResourcePermissionsChangedEvent>> captor =
        ArgumentCaptor.forClass(Consumer.class);
    verify(eventBus).subscribe(eq(ResourcePermissionsChangedEvent.class), captor.capture());

    Consumer<ResourcePermissionsChangedEvent> handler = captor.getValue();
    handler.accept(event);

    verify(checkResourceAccess)
        .invalidateAuthzCacheForTenantResource(tenantId, resourceType, resourceId);
    verify(checkResourceAccess, never()).invalidateAuthzCache(any(), any(), any(), any());
  }
}
