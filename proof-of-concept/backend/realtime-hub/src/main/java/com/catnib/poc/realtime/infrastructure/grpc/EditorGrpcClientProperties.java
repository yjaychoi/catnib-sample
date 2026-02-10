package com.catnib.poc.realtime.infrastructure.grpc;

import com.catnib.poc.common.grpc.GrpcTransportMode;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Typed configuration for realtime-hub outbound editor authorization gRPC client. */
@ConfigurationProperties(prefix = "catnib.grpc.editor")
public record EditorGrpcClientProperties(
    @Nullable String host, @Nullable Integer port, @Nullable GrpcTransportMode transportMode) {

  private static final String DEFAULT_HOST = "localhost";
  private static final int DEFAULT_PORT = 50053;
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
