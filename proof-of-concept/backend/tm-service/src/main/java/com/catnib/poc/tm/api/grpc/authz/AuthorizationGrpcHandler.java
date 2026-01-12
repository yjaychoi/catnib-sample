package com.catnib.poc.tm.api.grpc.authz;

import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.AuthorizationServiceGrpc;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.tm.dto.authz.ResourceAccessInfo;
import com.catnib.poc.tm.dto.authz.ResourceAccessQuery;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import io.grpc.stub.StreamObserver;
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

  public AuthorizationGrpcHandler(CheckResourceAccess checkResourceAccess) {
    this.checkResourceAccess = checkResourceAccess;
  }

  @Override
  public void canAccessResource(
      ResourceAccessRequest request, StreamObserver<AccessResponse> responseObserver) {
    // Map proto → DTO
    ResourceAccessQuery query =
        new ResourceAccessQuery(
            request.getUserId(),
            request.getTenantId(),
            request.getResourceType(),
            request.getResourceId());

    // Delegate to use case
    ResourceAccessInfo result = checkResourceAccess.execute(query);

    // Map DTO → proto
    AccessResponse response =
        AccessResponse.newBuilder()
            .setAllowed(result.isAllowed())
            .setReason(result.denyReason())
            .build();

    responseObserver.onNext(response);
    responseObserver.onCompleted();
  }
}
