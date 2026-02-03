package com.catnib.poc.common.tenant;

import com.catnib.poc.common.SaasCondition;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

@Component
@Conditional(SaasCondition.class)
@ConditionalOnProperty(
    name = "catnib.accounts.enabled",
    havingValue = "false",
    matchIfMissing = true)
public class NoopTenantDirectoryClient implements TenantDirectoryClient {

  private static final Logger log = LoggerFactory.getLogger(NoopTenantDirectoryClient.class);

  @Override
  public List<UUID> listActiveTenantIds() {
    log.warn("Accounts service disabled; TenantDirectoryClient returns empty tenant list.");
    return List.of();
  }

  @Override
  public boolean isTenantActive(UUID tenantId) {
    log.warn("Accounts service disabled; treating tenant {} as inactive.", tenantId);
    return false;
  }
}
