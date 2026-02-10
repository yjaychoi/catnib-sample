package com.catnib.poc.editor.infrastructure.grpc;

import com.catnib.poc.common.grpc.GrpcTransportMode;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Typed configuration for editor-service outbound TM authorization gRPC client. */
@ConfigurationProperties(prefix = "catnib.grpc.tm")
public record TmGrpcClientProperties(
    @Nullable String host, @Nullable Integer port, @Nullable GrpcTransportMode transportMode) {

  private static final String DEFAULT_HOST = "localhost";
  private static final int DEFAULT_PORT = 50052;
  private static final GrpcTransportMode DEFAULT_TRANSPORT_MODE = GrpcTransportMode.PLAINTEXT;

  public String getHost() {
    return host != null ? host : DEFAULT_HOST;
  }

  public int getPort() {
    return port != null ? port : DEFAULT_PORT;
  }

  public GrpcTransportMode getTransportMode() {
    return transportMode != null ? transportMode : DEFAULT_TRANSPORT_MODE;
  }
}
