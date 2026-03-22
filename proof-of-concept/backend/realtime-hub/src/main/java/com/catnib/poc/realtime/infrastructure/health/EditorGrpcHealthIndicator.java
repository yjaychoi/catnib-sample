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

/** Health indicator that verifies gRPC connectivity to editor-service authorization endpoint. */
@Component
@Conditional(SaasCondition.class)
public class EditorGrpcHealthIndicator implements HealthIndicator {

  private final Function<ResourceAccessRequest, AccessResponse> authzCheck;
  private final PrincipalContext principalContext;

  public EditorGrpcHealthIndicator(
      @Qualifier("editorAuthorizationCheck")
          Function<ResourceAccessRequest, AccessResponse> authzCheck,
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
                    .setResourceType(ResourceType.PROJECT.wireValue())
                    .setResourceId("00000000-0000-0000-0000-000000000000")
                    .setAction(ResourceAction.SUBSCRIBE)
                    .setResourceTypeEnum(ResourceType.PROJECT.toProto())
                    .build();
            @SuppressWarnings("unused")
            var response = authzCheck.apply(request);
            return Health.up().withDetail("grpc", "Editor service reachable").build();
          });
    } catch (io.grpc.StatusRuntimeException e) {
      return Health.down()
          .withDetail("grpc", "Editor service unreachable")
          .withDetail("grpc_status", e.getStatus().getCode().name())
          .withException(e)
          .build();
    } catch (Exception e) {
      return Health.down()
          .withDetail("grpc", "Editor service check failed")
          .withException(e)
          .build();
    }
  }
}
