package com.catnib.poc.documentio.infrastructure.grpc;

import com.catnib.poc.contracts.documentio.DeleteSourcePackageRequest;
import com.catnib.poc.contracts.documentio.GenerateExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GetExportArtifactRequest;
import com.catnib.poc.contracts.documentio.GetSourcePackageTopologyRequest;
import com.catnib.poc.contracts.documentio.ImportSourcePackageRequest;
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
 * Validates that document-io orchestration requests match inherited gRPC caller metadata.
 *
 * <p>This keeps editor-to-IO orchestration fail-closed under the end-user principal instead of
 * relying on implicit trusted service identity.
 */
@Component
public final class DocumentIoRequestValidationInterceptor implements ServerInterceptor {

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
        try {
          validateMessageContext(message, tenantId, userId);
        } catch (StatusRuntimeException e) {
          call.close(e.getStatus(), new Metadata());
          return;
        }
        super.onMessage(message);
      }
    };
  }

  private void validateMessageContext(Object message, UUID tenantId, UUID userId) {
    if (message instanceof ImportSourcePackageRequest request) {
      validateRequest(request.getTenantId(), request.getUserId(), tenantId, userId);
    } else if (message instanceof GetSourcePackageTopologyRequest request) {
      validateRequest(request.getTenantId(), request.getUserId(), tenantId, userId);
    } else if (message instanceof DeleteSourcePackageRequest request) {
      validateRequest(request.getTenantId(), request.getUserId(), tenantId, userId);
    } else if (message instanceof GenerateExportArtifactRequest request) {
      validateRequest(request.getTenantId(), request.getUserId(), tenantId, userId);
    } else if (message instanceof GetExportArtifactRequest request) {
      validateRequest(request.getTenantId(), request.getUserId(), tenantId, userId);
    }
  }

  private void validateRequest(
      String requestTenantId, String requestUserId, UUID tenantId, UUID userId) {
    GrpcRequestValidator.validateContextMatchesRequest(
        tenantId, userId, requestTenantId, requestUserId);
  }
}
