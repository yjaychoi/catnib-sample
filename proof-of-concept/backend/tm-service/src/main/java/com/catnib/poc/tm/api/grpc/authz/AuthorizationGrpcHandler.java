package com.catnib.poc.tm.api.grpc.authz;

import com.catnib.poc.common.grpc.GrpcRequestValidator;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.AuthorizationServiceGrpc;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.tm.dto.authz.ResourceAccessInfo;
import com.catnib.poc.tm.dto.authz.ResourceAccessQuery;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * gRPC handler for the {@code AuthorizationService} proto.
 *
 * <p>This is a thin gRPC adapter that maps proto types to service DTOs and delegates to the {@link
 * CheckResourceAccess} use case. It follows the same pattern as REST controllers: map input,
 * delegate to use case, map output.
 *
 * <p>Registered automatically by the {@link
 * com.catnib.poc.tm.infrastructure.grpc.GrpcServerRunner}.
 */
@Component
public class AuthorizationGrpcHandler
    extends AuthorizationServiceGrpc.AuthorizationServiceImplBase {

  private final CheckResourceAccess checkResourceAccess;
  private final PrincipalContext principalContext;

  public AuthorizationGrpcHandler(
      CheckResourceAccess checkResourceAccess, PrincipalContext principalContext) {
    this.checkResourceAccess = checkResourceAccess;
    this.principalContext = principalContext;
  }

  @Override
  public void canAccessResource(
      ResourceAccessRequest request, StreamObserver<AccessResponse> responseObserver) {
    try {
      UUID contextTenant = principalContext.tenantId();
      UUID contextUser = principalContext.userId();
      GrpcRequestValidator.validateContextMatchesRequest(
          contextTenant, contextUser, request.getTenantId(), request.getUserId());

      ResourceAccessQuery query =
          new ResourceAccessQuery(
              request.getUserId(),
              request.getTenantId(),
              request.getResourceType(),
              request.getResourceId());

      ResourceAccessInfo result = checkResourceAccess.execute(query);

      AccessResponse response =
          AccessResponse.newBuilder()
              .setAllowed(result.isAllowed())
              .setReason(result.denyReason() != null ? result.denyReason() : "")
              .build();

      responseObserver.onNext(response);
      responseObserver.onCompleted();
    } catch (StatusRuntimeException e) {
      responseObserver.onError(e);
    } catch (IllegalStateException e) {
      responseObserver.onError(
          Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
    }
  }
}
