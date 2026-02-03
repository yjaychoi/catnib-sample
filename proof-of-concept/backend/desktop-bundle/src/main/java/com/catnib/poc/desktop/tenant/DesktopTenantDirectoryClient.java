package com.catnib.poc.desktop.tenant;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.tenant.TenantDirectoryClient;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

@Component
@Conditional(DesktopCondition.class)
public class DesktopTenantDirectoryClient implements TenantDirectoryClient {

  @Override
  public List<UUID> listActiveTenantIds() {
    return List.of(TenantIds.DEFAULT_TENANT);
  }

  @Override
  public boolean isTenantActive(UUID tenantId) {
    return TenantIds.DEFAULT_TENANT.equals(tenantId);
  }
}
