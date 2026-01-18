package com.catnib.poc.realtime.infrastructure.health;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.event.ResourceTypes;
import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import java.util.function.Function;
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

  public TmGrpcHealthIndicator(Function<ResourceAccessRequest, AccessResponse> authzCheck) {
    this.authzCheck = authzCheck;
  }

  @Override
  public Health health() {
    try {
      // Use a well-known test resource for health check
      ResourceAccessRequest request =
          ResourceAccessRequest.newBuilder()
              .setTenantId(TenantIds.SYSTEM.toString())
              .setUserId(UserIds.DEFAULT_USER.toString())
              .setResourceType(ResourceTypes.TRANSLATION_MEMORY)
              .setResourceId("00000000-0000-0000-0000-000000000000") // Non-existent test ID
              .build();

      // Call gRPC service - we don't care about the result, only that it responds
      var unused = authzCheck.apply(request);

      return Health.up().withDetail("grpc", "TM service reachable").build();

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
