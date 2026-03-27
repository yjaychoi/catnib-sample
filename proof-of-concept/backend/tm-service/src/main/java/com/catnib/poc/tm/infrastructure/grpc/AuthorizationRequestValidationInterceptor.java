package com.catnib.poc.tm.infrastructure.grpc;

import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.platform.grpc.GrpcAuthorizationStatusDescriptions;
import com.catnib.poc.platform.grpc.GrpcMetadataKeys;
import com.catnib.poc.platform.grpc.GrpcRequestValidator;
import io.grpc.ForwardingServerCallListener.SimpleForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Validates that ResourceAccessRequest fields match gRPC metadata.
 *
 * <p>Defensive against caller/subject confusion. Handler still validates as backstop. Uses {@link
 * GrpcRequestValidator} for shared request/context validation.
 */
@Component
public final class AuthorizationRequestValidationInterceptor implements ServerInterceptor {

  @Override
  public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
      ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {

    String tenantHeader = headers.get(GrpcMetadataKeys.TENANT_ID);
    String userHeader = headers.get(GrpcMetadataKeys.USER_ID);

    if (tenantHeader == null || userHeader == null) {
      call.close(
          Status.UNAUTHENTICATED.withDescription(
              GrpcAuthorizationStatusDescriptions.MISSING_AUTHENTICATION_METADATA),
          new Metadata());
      return new ServerCall.Listener<>() {};
    }

    final UUID tenantId;
    final UUID userId;
    try {
      tenantId = UUID.fromString(tenantHeader);
      userId = UUID.fromString(userHeader);
    } catch (IllegalArgumentException e) {
      call.close(
          Status.INVALID_ARGUMENT.withDescription(
              GrpcAuthorizationStatusDescriptions.INVALID_METADATA_IDENTIFIERS),
          new Metadata());
      return new ServerCall.Listener<>() {};
    }

    ServerCall.Listener<ReqT> delegate = next.startCall(call, headers);
    return new SimpleForwardingServerCallListener<>(delegate) {
      @Override
      public void onMessage(ReqT message) {
        if (message instanceof ResourceAccessRequest req) {
          try {
            GrpcRequestValidator.validateContextMatchesRequest(
                tenantId, userId, req.getTenantId(), req.getUserId());
            if (req.getResourceTypeEnum()
                    == com.catnib.poc.contracts.types.ResourceType.RESOURCE_TYPE_UNSPECIFIED
                || req.getResourceTypeEnum()
                    == com.catnib.poc.contracts.types.ResourceType.UNRECOGNIZED) {
              throw Status.INVALID_ARGUMENT
                  .withDescription(GrpcAuthorizationStatusDescriptions.RESOURCE_TYPE_REQUIRED)
                  .asRuntimeException();
            }
            if (req.getAction()
                == com.catnib.poc.contracts.authz.ResourceAction.RESOURCE_ACTION_UNSPECIFIED) {
              throw Status.INVALID_ARGUMENT
                  .withDescription(GrpcAuthorizationStatusDescriptions.RESOURCE_ACTION_REQUIRED)
                  .asRuntimeException();
            }
          } catch (StatusRuntimeException e) {
            call.close(e.getStatus(), new Metadata());
            return;
          }
        }
        super.onMessage(message);
      }
    };
  }
}
