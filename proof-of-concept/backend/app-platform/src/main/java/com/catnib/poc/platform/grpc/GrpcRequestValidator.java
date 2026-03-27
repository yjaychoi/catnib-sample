package com.catnib.poc.platform.grpc;

import io.grpc.Status;
import java.util.UUID;

/** Shared validation for gRPC request fields matching context. */
public final class GrpcRequestValidator {

  private GrpcRequestValidator() {
    // Utility class
  }

  public static void validateContextMatchesRequest(
      UUID contextTenant, UUID contextUser, String requestTenantId, String requestUserId) {

    UUID requestTenant = parseUuid(requestTenantId);
    UUID requestUser = parseUuid(requestUserId);

    if (!contextTenant.equals(requestTenant)) {
      throw Status.INVALID_ARGUMENT
          .withDescription(GrpcAuthorizationStatusDescriptions.INVALID_REQUEST_CONTEXT_MISMATCH)
          .asRuntimeException();
    }
    if (!contextUser.equals(requestUser)) {
      throw Status.INVALID_ARGUMENT
          .withDescription(GrpcAuthorizationStatusDescriptions.INVALID_REQUEST_CONTEXT_MISMATCH)
          .asRuntimeException();
    }
  }

  private static UUID parseUuid(String value) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      throw Status.INVALID_ARGUMENT
          .withDescription(GrpcAuthorizationStatusDescriptions.INVALID_REQUEST_IDENTIFIERS)
          .asRuntimeException();
    }
  }
}
