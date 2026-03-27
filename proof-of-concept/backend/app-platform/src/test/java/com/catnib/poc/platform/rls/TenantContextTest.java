package com.catnib.poc.platform.rls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class TenantContextTest {

  @AfterEach
  void cleanup() {
    TenantContext.clear();
  }

  @Test
  void shouldSetAndGetTenant() {
    UUID tenantId = UUID.randomUUID();

    TenantContext.set(tenantId);

    assertThat(TenantContext.get()).isEqualTo(tenantId);
    assertThat(TenantContext.getRequired()).isEqualTo(tenantId);
  }

  @Test
  void shouldReturnNullWhenNotSet() {
    assertThat(TenantContext.get()).isNull();
  }

  @Test
  void shouldThrowWhenGetRequiredAndNotSet() {
    assertThatThrownBy(() -> TenantContext.getRequired())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("No tenant in context");
  }

  @Test
  void shouldClearTenantContext() {
    UUID tenantId = UUID.randomUUID();
    TenantContext.set(tenantId);

    TenantContext.clear();

    assertThat(TenantContext.get()).isNull();
  }

  @Test
  void shouldBeThreadLocal() throws Exception {
    UUID mainThreadTenant = UUID.randomUUID();
    TenantContext.set(mainThreadTenant);

    UUID[] otherThreadTenant = new UUID[1];
    Thread thread =
        new Thread(
            () -> {
              // Other thread should not see main thread's tenant
              assertThat(TenantContext.get()).isNull();

              // Set different tenant in this thread
              UUID thisTenant = UUID.randomUUID();
              TenantContext.set(thisTenant);
              otherThreadTenant[0] = thisTenant;

              // This thread should see its own tenant
              assertThat(TenantContext.get()).isEqualTo(thisTenant);
            });

    thread.start();
    thread.join();

    // Main thread should still see its own tenant
    assertThat(TenantContext.get()).isEqualTo(mainThreadTenant);
    assertThat(TenantContext.get()).isNotEqualTo(otherThreadTenant[0]);
  }
}
