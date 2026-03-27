package com.catnib.poc.tm.api.grpc.authz;

import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.AuthorizationServiceGrpc;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.grpc.GrpcAuthorizationRequestError;
import com.catnib.poc.platform.grpc.GrpcAuthorizationRequestException;
import com.catnib.poc.platform.grpc.GrpcAuthorizationStatusDescriptions;
import com.catnib.poc.platform.grpc.GrpcRequestValidator;
import com.catnib.poc.platform.security.PrincipalContext;
import com.catnib.poc.tm.dto.authz.ResourceAccessInfo;
import com.catnib.poc.tm.dto.authz.ResourceAccessQuery;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

  private static final Logger log = LoggerFactory.getLogger(AuthorizationGrpcHandler.class);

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
              toDomainResourceType(request.getResourceTypeEnum()),
              request.getResourceId(),
              toDomainAction(request.getAction()));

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
    } catch (GrpcAuthorizationRequestException e) {
      responseObserver.onError(
          Status.INVALID_ARGUMENT.withDescription(e.error().description()).asRuntimeException());
    } catch (IllegalStateException e) {
      log.warn("Authorization request failed", e);
      responseObserver.onError(
          Status.INTERNAL
              .withDescription(GrpcAuthorizationStatusDescriptions.INTERNAL_AUTHORIZATION_FAILURE)
              .asRuntimeException());
    } catch (IllegalArgumentException e) {
      log.warn("Invalid authorization request", e);
      responseObserver.onError(
          Status.INVALID_ARGUMENT
              .withDescription(GrpcAuthorizationStatusDescriptions.INVALID_AUTHORIZATION_REQUEST)
              .asRuntimeException());
    }
  }

  private ResourceAction toDomainAction(com.catnib.poc.contracts.authz.ResourceAction action) {
    return switch (action) {
      case READ -> ResourceAction.READ;
      case WRITE -> ResourceAction.WRITE;
      case DELETE -> ResourceAction.DELETE;
      case SUBSCRIBE -> ResourceAction.SUBSCRIBE;
      case MANAGE_PERMISSIONS -> ResourceAction.MANAGE_PERMISSIONS;
      case RESOURCE_ACTION_UNSPECIFIED, UNRECOGNIZED ->
          throw new GrpcAuthorizationRequestException(
              GrpcAuthorizationRequestError.RESOURCE_ACTION_REQUIRED);
    };
  }

  private ResourceType toDomainResourceType(
      com.catnib.poc.contracts.types.ResourceType resourceType) {
    return switch (resourceType) {
      case TRANSLATION_MEMORY -> ResourceType.TRANSLATION_MEMORY;
      case PROJECT -> ResourceType.PROJECT;
      case DOCUMENT -> ResourceType.DOCUMENT;
      case RESOURCE_TYPE_UNSPECIFIED, UNRECOGNIZED ->
          throw new GrpcAuthorizationRequestException(
              GrpcAuthorizationRequestError.RESOURCE_TYPE_REQUIRED);
    };
  }
}
