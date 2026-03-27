package com.catnib.poc.platform.grpc;

/** Network transport mode for ingress-routed gRPC client channels. */
public enum GrpcTransportMode {
  PLAINTEXT,
  TLS
}
