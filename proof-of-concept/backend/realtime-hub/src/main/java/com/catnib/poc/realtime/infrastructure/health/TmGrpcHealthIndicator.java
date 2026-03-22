package com.catnib.poc.realtime.infrastructure.health;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.authz.ResourceType;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.contracts.authz.ResourceAction;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

/**
 * Health indicator that verifies gRPC connectivity to TM service.
 *
 * <p>Uses a lightweight authorization check with a well-known test resource. Only active in SaaS
 * mode (desktop uses in-process gRPC which doesn't fail).
 */
@Component
@Conditional(SaasCondition.class)
public class TmGrpcHealthIndicator implements HealthIndicator {

  private final Function<ResourceAccessRequest, AccessResponse> authzCheck;
  private final PrincipalContext principalContext;

  public TmGrpcHealthIndicator(
      @Qualifier("tmAuthorizationCheck") Function<ResourceAccessRequest, AccessResponse> authzCheck,
      PrincipalContext principalContext) {
    this.authzCheck = authzCheck;
    this.principalContext = principalContext;
  }

  @Override
  public Health health() {
    try {
      return principalContext.withSystemContext(
          () -> {
            ResourceAccessRequest request =
                ResourceAccessRequest.newBuilder()
                    .setTenantId(TenantIds.SYSTEM.toString())
                    .setUserId(UserIds.SYSTEM.toString())
                    .setResourceType(ResourceType.TRANSLATION_MEMORY.wireValue())
                    .setResourceId("00000000-0000-0000-0000-000000000000")
                    .setAction(ResourceAction.SUBSCRIBE)
                    .setResourceTypeEnum(ResourceType.TRANSLATION_MEMORY.toProto())
                    .build();

            @SuppressWarnings("unused")
            var response = authzCheck.apply(request);
            return Health.up().withDetail("grpc", "TM service reachable").build();
          });

    } catch (io.grpc.StatusRuntimeException e) {
      return Health.down()
          .withDetail("grpc", "TM service unreachable")
          .withDetail("grpc_status", e.getStatus().getCode().name())
          .withException(e)
          .build();
    } catch (Exception e) {
      return Health.down().withDetail("grpc", "TM service check failed").withException(e).build();
    }
  }
}
