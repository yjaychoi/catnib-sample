package com.catnib.poc.platform.grpc;

/** Typed invalid-request reasons for authorization gRPC adapters. */
public enum GrpcAuthorizationRequestError {
  RESOURCE_TYPE_REQUIRED(GrpcAuthorizationStatusDescriptions.RESOURCE_TYPE_REQUIRED),
  RESOURCE_ACTION_REQUIRED(GrpcAuthorizationStatusDescriptions.RESOURCE_ACTION_REQUIRED),
  INVALID_AUTHORIZATION_REQUEST(GrpcAuthorizationStatusDescriptions.INVALID_AUTHORIZATION_REQUEST);

  private final String description;

  GrpcAuthorizationRequestError(String description) {
    this.description = description;
  }

  public String description() {
    return description;
  }
}
