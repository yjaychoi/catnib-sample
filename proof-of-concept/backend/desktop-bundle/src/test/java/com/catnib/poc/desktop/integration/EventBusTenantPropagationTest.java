package com.catnib.poc.desktop.integration;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.authz.ResourceType;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.TenantAwareEventHandler;
import com.catnib.poc.common.rls.TenantContext;
import com.catnib.poc.common.security.InternalPrincipalAuthentication;
import com.catnib.poc.contracts.events.ResourcePermissionsChangedEvent;
import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

@BaseDesktopIntegrationTest
class EventBusTenantPropagationTest {

  @Autowired private EventBus eventBus;
  @Autowired private TenantAwareEventHandler tenantAwareEventHandler;

  @Test
  void tenantAwareHandlerSetsContext() throws Exception {
    UUID tenantId = UUID.randomUUID();
    CountDownLatch latch = new CountDownLatch(1);
    AtomicReference<UUID> observedTenant = new AtomicReference<>();
    AtomicReference<UUID> observedUser = new AtomicReference<>();

    eventBus.subscribe(
        ResourcePermissionsChangedEvent.class,
        tenantAwareEventHandler.wrapWithSystemUser(
            event -> {
              UUID tenant = requireNonNull(TenantContext.get(), "expected tenant context");
              observedTenant.set(tenant);
              Authentication auth =
                  requireNonNull(
                      SecurityContextHolder.getContext().getAuthentication(), "expected auth");
              InternalPrincipalAuthentication internal = (InternalPrincipalAuthentication) auth;
              observedUser.set(internal.getUserId());
              latch.countDown();
            },
            ResourcePermissionsChangedEvent::getTenantId));

    ResourcePermissionsChangedEvent event =
        ResourcePermissionsChangedEvent.newBuilder()
            .setTenantId(tenantId.toString())
            .setResourceId(UUID.randomUUID().toString())
            .setResourceTypeEnum(ResourceType.TRANSLATION_MEMORY.toProto())
            .setReason("test")
            .build();

    eventBus.publish(event);

    assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(observedTenant.get()).isEqualTo(tenantId);
    assertThat(observedUser.get()).isEqualTo(UserIds.SYSTEM);
  }
}
