package com.catnib.poc.common.grpc;

import io.grpc.Status;
import java.util.UUID;

/** Shared validation for gRPC request fields matching context. */
public final class GrpcRequestValidator {

  private GrpcRequestValidator() {
    // Utility class
  }

  public static void validateContextMatchesRequest(
      UUID contextTenant, UUID contextUser, String requestTenantId, String requestUserId) {

    UUID requestTenant = parseUuid(requestTenantId, "tenant_id");
    UUID requestUser = parseUuid(requestUserId, "user_id");

    if (!contextTenant.equals(requestTenant)) {
      throw Status.INVALID_ARGUMENT
          .withDescription("Request tenant_id does not match context")
          .asRuntimeException();
    }
    if (!contextUser.equals(requestUser)) {
      throw Status.INVALID_ARGUMENT
          .withDescription("Request user_id does not match context")
          .asRuntimeException();
    }
  }

  private static UUID parseUuid(String value, String fieldName) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      throw Status.INVALID_ARGUMENT
          .withDescription("Invalid UUID for " + fieldName + ": " + value)
          .asRuntimeException();
    }
  }
}
