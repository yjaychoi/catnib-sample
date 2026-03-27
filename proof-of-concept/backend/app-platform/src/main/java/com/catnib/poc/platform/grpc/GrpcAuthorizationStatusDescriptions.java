package com.catnib.poc.platform.grpc;

/** Stable client-safe gRPC status descriptions for authorization flows. */
public final class GrpcAuthorizationStatusDescriptions {

  public static final String MISSING_AUTHENTICATION_METADATA =
      "Missing required authentication metadata";
  public static final String INVALID_REQUEST_CONTEXT_MISMATCH =
      "Request context does not match authenticated subject";
  public static final String INVALID_REQUEST_IDENTIFIERS =
      "Invalid resource authorization request identifiers";
  public static final String INVALID_METADATA_IDENTIFIERS = "Invalid gRPC metadata identifiers";
  public static final String RESOURCE_TYPE_REQUIRED = "Resource type is required";
  public static final String RESOURCE_ACTION_REQUIRED = "Resource action is required";
  public static final String INVALID_AUTHORIZATION_REQUEST = "Invalid authorization request";
  public static final String INTERNAL_AUTHORIZATION_FAILURE = "Authorization service failed";

  private GrpcAuthorizationStatusDescriptions() {
    // Utility class
  }
}
