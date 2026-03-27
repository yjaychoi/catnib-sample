package com.catnib.poc.platform.grpc;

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

  /**
   * Creates a network gRPC channel after validating target routing and transport policy.
   *
   * @param upstreamName descriptive upstream name for diagnostics
   * @param upstream resolved upstream target and policy metadata
   * @param tenantInterceptor interceptor that propagates tenant/user/authority metadata
   * @return configured managed channel
   */
  public ManagedChannel createChannel(
      String upstreamName,
      GrpcUpstreamRegistryProperties.ResolvedUpstream upstream,
      TenantPropagatingClientInterceptor tenantInterceptor) {
    String normalizedHost = normalizeHost(upstream.host());
    validateTarget(upstreamName, upstream, normalizedHost);
    log.info(
        "Creating ingress gRPC channel to {} via {}:{} (transport={})",
        upstreamName,
        normalizedHost,
        upstream.port(),
        upstream.transportMode());
    ManagedChannelBuilder<?> builder =
        ManagedChannelBuilder.forAddress(normalizedHost, upstream.port());
    if (upstream.transportMode() == GrpcTransportMode.PLAINTEXT) {
      builder.usePlaintext();
    } else {
      builder.useTransportSecurity();
    }
    return builder.intercept(tenantInterceptor).build();
  }

  private void validateTarget(
      String upstreamName, GrpcUpstreamRegistryProperties.ResolvedUpstream upstream, String host) {
    if (host.isBlank()) {
      throw new IllegalStateException(upstreamName + " gRPC host must not be blank");
    }
    if (upstream.port() <= 0 || upstream.port() > 65_535) {
      throw new IllegalStateException(upstreamName + " gRPC port must be between 1 and 65535");
    }

    boolean localTarget = LOCAL_HOSTS.contains(host);
    if (localTarget && upstream.localDirectServicePorts().contains(upstream.port())) {
      throw new IllegalStateException(
          upstreamName
              + " gRPC target points to direct service runtime port "
              + upstream.port()
              + ". Use ingress ports "
              + upstream.localIngressPorts()
              + " instead.");
    }
    if (localTarget && !upstream.localIngressPorts().contains(upstream.port())) {
      throw new IllegalStateException(
          upstreamName
              + " gRPC local target "
              + host
              + ":"
              + upstream.port()
              + " is not a supported ingress endpoint "
              + upstream.localIngressPorts()
              + ".");
    }
    if (!localTarget && upstream.transportMode() == GrpcTransportMode.PLAINTEXT) {
      throw new IllegalStateException(
          upstreamName
              + " gRPC non-local target must use TLS transport mode. Configure "
              + "catnib.grpc.upstreams."
              + upstream.upstreamKey()
              + ".transport-mode to TLS.");
    }
  }

  private String normalizeHost(String host) {
    return host.trim().toLowerCase(Locale.ROOT);
  }
}
