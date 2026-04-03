package com.catnib.poc.documentio.infrastructure.grpc;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Typed configuration for document-io-service gRPC server binding. */
@ConfigurationProperties(prefix = "catnib.grpc")
public record GrpcServerProperties(@Nullable Integer serverPort) {

  private static final int DEFAULT_SERVER_PORT = 50056;

  public int getServerPort() {
    return serverPort != null ? serverPort : DEFAULT_SERVER_PORT;
  }
}
