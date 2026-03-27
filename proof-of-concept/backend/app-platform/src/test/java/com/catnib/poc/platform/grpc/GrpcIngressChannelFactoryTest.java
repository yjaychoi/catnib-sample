package com.catnib.poc.platform.grpc;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.grpc.ManagedChannel;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class GrpcIngressChannelFactoryTest {

  private final GrpcIngressChannelFactory factory = new GrpcIngressChannelFactory();
  private final TenantPropagatingClientInterceptor interceptor =
      Mockito.mock(TenantPropagatingClientInterceptor.class);

  @Test
  void allowsLocalIngressPlaintext() {
    ManagedChannel channel =
        factory.createChannel(
            "tm-service",
            resolved("tm", "localhost", 50052, GrpcTransportMode.PLAINTEXT, 50052, 50051),
            interceptor);
    channel.shutdownNow();
  }

  @Test
  void rejectsDirectRuntimePortOnLocalHost() {
    assertThatThrownBy(
            () ->
                factory.createChannel(
                    "tm-service",
                    resolved("tm", "localhost", 50051, GrpcTransportMode.PLAINTEXT, 50052, 50051),
                    interceptor))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("direct service runtime port");
  }

  @Test
  void rejectsNonIngressLocalPort() {
    assertThatThrownBy(
            () ->
                factory.createChannel(
                    "editor-service",
                    resolved(
                        "editor", "localhost", 60000, GrpcTransportMode.PLAINTEXT, 50053, 50054),
                    interceptor))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("supported ingress endpoint");
  }

  @Test
  void rejectsPlaintextForNonLocalTarget() {
    assertThatThrownBy(
            () ->
                factory.createChannel(
                    "tm-service",
                    resolved(
                        "tm",
                        "grpc.internal.example",
                        443,
                        GrpcTransportMode.PLAINTEXT,
                        50052,
                        50051),
                    interceptor))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("must use TLS");
  }

  @Test
  void allowsTlsForNonLocalTarget() {
    ManagedChannel channel =
        factory.createChannel(
            "tm-service",
            resolved("tm", "grpc.internal.example", 443, GrpcTransportMode.TLS, 50052, 50051),
            interceptor);
    channel.shutdownNow();
  }

  @Test
  void allowsConfiguredThirdUpstreamWithoutEditingFactoryLogic() {
    ManagedChannel channel =
        factory.createChannel(
            "document-service",
            resolved("document", "localhost", 50060, GrpcTransportMode.PLAINTEXT, 50060, 50061),
            interceptor);
    channel.shutdownNow();
  }

  private static GrpcUpstreamRegistryProperties.ResolvedUpstream resolved(
      String upstreamKey,
      String host,
      int port,
      GrpcTransportMode transportMode,
      int ingressPort,
      int directServicePort) {
    return new GrpcUpstreamRegistryProperties.ResolvedUpstream(
        upstreamKey, host, port, transportMode, Set.of(ingressPort), Set.of(directServicePort));
  }
}
