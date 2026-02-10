package com.catnib.poc.common.grpc;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Centralized builder for ingress-routed network gRPC channels.
 *
 * <p>Services must not directly dial peer runtime gRPC ports. This factory enforces local-dev
 * ingress-only routing and non-local TLS policy.
 */
@Component
public class GrpcIngressChannelFactory {

  private static final Logger log = LoggerFactory.getLogger(GrpcIngressChannelFactory.class);
  private static final Set<String> LOCAL_HOSTS =
      Set.of("localhost", "127.0.0.1", "::1", "host.docker.internal");
  private static final Set<Integer> LOCAL_INGRESS_PORTS = Set.of(50052, 50053);
  private static final Set<Integer> LOCAL_DIRECT_SERVICE_PORTS = Set.of(50051, 50054);

  /**
   * Creates a network gRPC channel after validating target routing and transport policy.
   *
   * @param upstreamName descriptive upstream name for diagnostics
   * @param host target host
   * @param port target port
   * @param transportMode ingress transport mode
   * @param tenantInterceptor interceptor that propagates tenant/user/authority metadata
   * @return configured managed channel
   */
  public ManagedChannel createChannel(
      String upstreamName,
      String host,
      int port,
      GrpcTransportMode transportMode,
      TenantPropagatingClientInterceptor tenantInterceptor) {
    String normalizedHost = normalizeHost(host);
    validateTarget(upstreamName, normalizedHost, port, transportMode);
    log.info(
        "Creating ingress gRPC channel to {} via {}:{} (transport={})",
        upstreamName,
        normalizedHost,
        port,
        transportMode);
    ManagedChannelBuilder<?> builder = ManagedChannelBuilder.forAddress(normalizedHost, port);
    if (transportMode == GrpcTransportMode.PLAINTEXT) {
      builder.usePlaintext();
    } else {
      builder.useTransportSecurity();
    }
    return builder.intercept(tenantInterceptor).build();
  }

  private void validateTarget(
      String upstreamName, String host, int port, GrpcTransportMode transportMode) {
    if (host.isBlank()) {
      throw new IllegalStateException(upstreamName + " gRPC host must not be blank");
    }
    if (port <= 0 || port > 65_535) {
      throw new IllegalStateException(upstreamName + " gRPC port must be between 1 and 65535");
    }

    boolean localTarget = LOCAL_HOSTS.contains(host);
    if (localTarget && LOCAL_DIRECT_SERVICE_PORTS.contains(port)) {
      throw new IllegalStateException(
          upstreamName
              + " gRPC target points to direct service runtime port "
              + port
              + ". Use ingress ports 50052/50053 instead.");
    }
    if (localTarget && !LOCAL_INGRESS_PORTS.contains(port)) {
      throw new IllegalStateException(
          upstreamName
              + " gRPC local target "
              + host
              + ":"
              + port
              + " is not a supported ingress endpoint (50052/50053).");
    }
    if (!localTarget && transportMode == GrpcTransportMode.PLAINTEXT) {
      throw new IllegalStateException(
          upstreamName
              + " gRPC non-local target must use TLS transport mode. Configure "
              + "catnib.grpc.tm.transport-mode or catnib.grpc.editor.transport-mode to TLS.");
    }
  }

  private String normalizeHost(String host) {
    return host.trim().toLowerCase(Locale.ROOT);
  }
}
