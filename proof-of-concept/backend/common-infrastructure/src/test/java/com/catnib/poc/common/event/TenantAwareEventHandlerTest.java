package com.catnib.poc.common.event;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.rls.TenantContext;
import com.catnib.poc.common.security.DefaultPrincipalContext;
import com.catnib.poc.common.security.InternalPrincipalAuthentication;
import com.catnib.poc.common.security.PrincipalContext;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

class TenantAwareEventHandlerTest {

  private final PrincipalContext principalContext = new DefaultPrincipalContext();
  private final TenantAwareEventHandler handler = new TenantAwareEventHandler(principalContext);

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    TenantContext.clear();
  }

  @Test
  void wrapWithSystemUserSetsContext() {
    UUID tenantId = UUID.randomUUID();
    AtomicReference<UUID> observedTenant = new AtomicReference<>();
    AtomicReference<UUID> observedUser = new AtomicReference<>();

    handler
        .wrapWithSystemUser(
            event -> {
              UUID tenant = requireNonNull(TenantContext.get(), "expected tenant context");
              observedTenant.set(tenant);
              Authentication auth =
                  requireNonNull(
                      SecurityContextHolder.getContext().getAuthentication(), "expected auth");
              InternalPrincipalAuthentication internal = (InternalPrincipalAuthentication) auth;
              observedUser.set(internal.getUserId());
            },
            TestEvent::tenantId)
        .accept(new TestEvent(tenantId.toString()));

    assertThat(observedTenant.get()).isEqualTo(tenantId);
    assertThat(observedUser.get()).isEqualTo(UserIds.SYSTEM);
    assertThat(TenantContext.get()).isNull();
  }

  @Test
  void wrapWithSystemUserThrowsWhenTenantMissing() {
    assertThatThrownBy(
            () ->
                handler
                    .wrapWithSystemUser(event -> {}, TestEvent::tenantId)
                    .accept(new TestEvent("")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("missing tenant_id");
  }

  private record TestEvent(String tenantId) {}
}
