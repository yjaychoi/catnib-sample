package com.catnib.poc.common.grpc;

/** Network transport mode for ingress-routed gRPC client channels. */
public enum GrpcTransportMode {
  PLAINTEXT,
  TLS
}
