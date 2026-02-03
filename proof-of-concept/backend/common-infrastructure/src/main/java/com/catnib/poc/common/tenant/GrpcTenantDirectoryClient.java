package com.catnib.poc.common.tenant;

import com.catnib.poc.common.SaasCondition;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

@Component
@Conditional(SaasCondition.class)
@ConditionalOnProperty(name = "catnib.accounts.enabled", havingValue = "true")
public class GrpcTenantDirectoryClient implements TenantDirectoryClient {

  @Override
  public List<UUID> listActiveTenantIds() {
    // TODO(accounts): Replace with real gRPC client when Accounts service exists.
    throw new UnsupportedOperationException(
        "Accounts service not yet implemented. Enable only when accounts is available.");
  }

  @Override
  public boolean isTenantActive(UUID tenantId) {
    // TODO(accounts): Replace with real gRPC client when Accounts service exists.
    throw new UnsupportedOperationException(
        "Accounts service not yet implemented. Enable only when accounts is available.");
  }
}
