package com.catnib.poc.platform.rls;

import com.catnib.poc.platform.jpa.SecurityTenantResolver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Guard for missing TenantContext in RLS-protected DataSource.
 *
 * <p>Allows missing tenant only during EMF validation (validate-only) or when explicitly enabled
 * for diagnostics.
 */
@Component
public class RlsTenantContextGuard {

  private final boolean allowMissingTenant;

  public RlsTenantContextGuard(
      @Value("${catnib.rls.allow-missing-tenant:false}") boolean allowMissingTenant) {
    this.allowMissingTenant = allowMissingTenant;
  }

  public boolean isMissingTenantAllowed() {
    return allowMissingTenant || SecurityTenantResolver.isEmfValidationPhase();
  }
}
