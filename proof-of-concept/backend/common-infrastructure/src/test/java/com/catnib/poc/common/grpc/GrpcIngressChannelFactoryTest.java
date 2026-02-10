package com.catnib.poc.common.grpc;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.grpc.ManagedChannel;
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
            "tm-service", "localhost", 50052, GrpcTransportMode.PLAINTEXT, interceptor);
    channel.shutdownNow();
  }

  @Test
  void rejectsDirectRuntimePortOnLocalHost() {
    assertThatThrownBy(
            () ->
                factory.createChannel(
                    "tm-service", "localhost", 50051, GrpcTransportMode.PLAINTEXT, interceptor))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("direct service runtime port");
  }

  @Test
  void rejectsNonIngressLocalPort() {
    assertThatThrownBy(
            () ->
                factory.createChannel(
                    "editor-service", "localhost", 60000, GrpcTransportMode.PLAINTEXT, interceptor))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("supported ingress endpoint");
  }

  @Test
  void rejectsPlaintextForNonLocalTarget() {
    assertThatThrownBy(
            () ->
                factory.createChannel(
                    "tm-service",
                    "grpc.internal.example",
                    443,
                    GrpcTransportMode.PLAINTEXT,
                    interceptor))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("must use TLS");
  }

  @Test
  void allowsTlsForNonLocalTarget() {
    ManagedChannel channel =
        factory.createChannel(
            "tm-service", "grpc.internal.example", 443, GrpcTransportMode.TLS, interceptor);
    channel.shutdownNow();
  }
}
