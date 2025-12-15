package com.catnib.poc.editor.infrastructure.grpc;

import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.contracts.TmHelloServiceGrpc;
import com.catnib.poc.contracts.TmHelloServiceGrpc.TmHelloServiceBlockingStub;
import io.grpc.ManagedChannel;
import jakarta.annotation.PreDestroy;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * gRPC client configuration for communicating with the TM service.
 *
 * <p>Provides functional beans/adapters that implement standard Java Functional interfaces (like
 * {@link Function}) to relay requests to the TM service via gRPC.
 *
 * <p>Uses a {@link ManagedChannel} that is injected based on the active profile:
 *
 * <ul>
 *   <li>{@code saas} - Network channel to remote TM service
 *   <li>{@code desktop} - In-process channel for same-JVM communication
 * </ul>
 *
 * @see GrpcClientConfig
 */
@Configuration
public class TmGrpcClient {

  private final ManagedChannel channel;

  /**
   * Creates a new TM gRPC client configuration.
   *
   * @param channel the gRPC channel to use (injected by {@link GrpcClientConfig})
   */
  @Autowired
  public TmGrpcClient(@Qualifier("tmChannel") ManagedChannel channel) {
    this.channel = channel;
  }

  /** Provides the function to relay hello requests to the TM service. */
  @Bean
  public Function<HelloRequest, HelloResponse> helloRelay() {
    TmHelloServiceBlockingStub stub = TmHelloServiceGrpc.newBlockingStub(channel);
    return stub::sayHello;
  }

  @PreDestroy
  public void shutdown() {
    channel.shutdown();
  }
}
