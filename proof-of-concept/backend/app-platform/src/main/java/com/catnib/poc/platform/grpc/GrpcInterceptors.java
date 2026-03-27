package com.catnib.poc.platform.grpc;

import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.ServerServiceDefinition;
import java.util.List;

/** Applies interceptors in the order provided. */
public final class GrpcInterceptors {

  private GrpcInterceptors() {
    // Utility class
  }

  public static ServerServiceDefinition interceptOrdered(
      ServerServiceDefinition service, List<ServerInterceptor> interceptors) {
    return ServerInterceptors.interceptForward(service, interceptors);
  }
}
