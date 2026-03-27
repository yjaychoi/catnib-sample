package com.catnib.poc.platform.grpc;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Canonical registry-backed configuration for ingress-routed gRPC upstreams. */
@ConfigurationProperties(prefix = "catnib.grpc")
public record GrpcUpstreamRegistryProperties(@Nullable Map<String, UpstreamProperties> upstreams) {

  private static final String DEFAULT_HOST = "localhost";
  private static final GrpcTransportMode DEFAULT_TRANSPORT_MODE = GrpcTransportMode.PLAINTEXT;

  /** Resolves one upstream using canonical registry config with service-owned defaults. */
  public ResolvedUpstream resolve(
      String upstreamKey, int defaultIngressPort, int defaultDirectServicePort) {
    UpstreamProperties configured = upstreams != null ? upstreams.get(upstreamKey) : null;
    if (configured == null) {
      return new ResolvedUpstream(
          upstreamKey,
          DEFAULT_HOST,
          defaultIngressPort,
          DEFAULT_TRANSPORT_MODE,
          Set.of(defaultIngressPort),
          Set.of(defaultDirectServicePort));
    }
    return configured.resolve(upstreamKey, defaultIngressPort, defaultDirectServicePort);
  }

  /** Canonical per-upstream registry entry. */
  public record UpstreamProperties(
      @Nullable String host,
      @Nullable Integer port,
      @Nullable GrpcTransportMode transportMode,
      @Nullable Set<Integer> localIngressPorts,
      @Nullable Set<Integer> localDirectServicePorts) {

    private ResolvedUpstream resolve(
        String upstreamKey, int defaultIngressPort, int defaultDirectServicePort) {
      return new ResolvedUpstream(
          upstreamKey,
          host != null && !host.isBlank() ? host : DEFAULT_HOST,
          port != null ? port : defaultIngressPort,
          transportMode != null ? transportMode : DEFAULT_TRANSPORT_MODE,
          sanitizePorts(
              localIngressPorts != null ? localIngressPorts : Set.of(defaultIngressPort),
              upstreamKey,
              "local-ingress-ports"),
          sanitizePorts(
              localDirectServicePorts != null
                  ? localDirectServicePorts
                  : Set.of(defaultDirectServicePort),
              upstreamKey,
              "local-direct-service-ports"));
    }
  }

  /** Effective upstream used by client construction and ingress validation. */
  public record ResolvedUpstream(
      String upstreamKey,
      String host,
      int port,
      GrpcTransportMode transportMode,
      Set<Integer> localIngressPorts,
      Set<Integer> localDirectServicePorts) {}

  private static Set<Integer> sanitizePorts(
      Set<Integer> ports, String upstreamKey, String fieldName) {
    if (ports.isEmpty()) {
      throw new IllegalArgumentException(
          "catnib.grpc.upstreams." + upstreamKey + "." + fieldName + " must not be empty");
    }
    LinkedHashSet<Integer> normalized = new LinkedHashSet<>();
    for (Integer port : ports) {
      if (port == null || port <= 0 || port > 65_535) {
        throw new IllegalArgumentException(
            "catnib.grpc.upstreams."
                + upstreamKey
                + "."
                + fieldName
                + " must contain only ports between 1 and 65535");
      }
      normalized.add(port);
    }
    return Set.copyOf(normalized);
  }
}
