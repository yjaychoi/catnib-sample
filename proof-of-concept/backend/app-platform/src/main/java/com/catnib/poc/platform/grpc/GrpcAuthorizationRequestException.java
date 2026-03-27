package com.catnib.poc.platform.grpc;

/** Typed exception for invalid authorization requests in gRPC adapters. */
public final class GrpcAuthorizationRequestException extends RuntimeException {

  private final GrpcAuthorizationRequestError error;

  public GrpcAuthorizationRequestException(GrpcAuthorizationRequestError error) {
    super(error.description());
    this.error = error;
  }

  public GrpcAuthorizationRequestException(GrpcAuthorizationRequestError error, Throwable cause) {
    super(error.description(), cause);
    this.error = error;
  }

  public GrpcAuthorizationRequestError error() {
    return error;
  }
}
