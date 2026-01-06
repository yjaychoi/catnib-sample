package com.catnib.poc.editor.infrastructure.grpc;

import com.catnib.poc.common.grpc.GrpcProperties;
import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.contracts.TmHelloServiceGrpc;
import com.catnib.poc.contracts.TmHelloServiceGrpc.TmHelloServiceBlockingStub;
import io.grpc.ManagedChannel;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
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
 * <p>Deadlines are applied to all gRPC calls via {@link GrpcProperties#getDeadlineDefault()}.
 *
 * @see GrpcClientConfig
 * @see GrpcProperties
 */
@Configuration
@EnableConfigurationProperties(GrpcProperties.class)
public class TmGrpcClient {

  private static final Logger log = LoggerFactory.getLogger(TmGrpcClient.class);

  private final ManagedChannel channel;
  private final GrpcProperties properties;

  /**
   * Creates a new TM gRPC client configuration.
   *
   * @param channel the gRPC channel to use (injected by {@link GrpcClientConfig})
   * @param properties gRPC configuration properties for deadlines and timeouts
   */
  @Autowired
  public TmGrpcClient(@Qualifier("tmChannel") ManagedChannel channel, GrpcProperties properties) {
    this.channel = channel;
    this.properties = properties;
  }

  /**
   * Provides the function to relay hello requests to the TM service.
   *
   * <p>Each call has a deadline applied via {@link GrpcProperties#getDeadlineDefault()}.
   */
  @Bean
  public Function<HelloRequest, HelloResponse> helloRelay() {
    TmHelloServiceBlockingStub stub = TmHelloServiceGrpc.newBlockingStub(channel);
    return request ->
        stub.withDeadlineAfter(properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
            .sayHello(request);
  }

  /**
   * Gracefully shuts down the gRPC channel, waiting for in-flight requests to complete.
   *
   * <p>Uses {@link GrpcProperties#getShutdownTimeout()} as the maximum wait time.
   */
  @PreDestroy
  public void shutdown() {
    log.info("Shutting down gRPC channel to TM service");
    channel.shutdown();
    try {
      long timeoutSeconds = properties.getShutdownTimeout().toSeconds();
      if (!channel.awaitTermination(timeoutSeconds, TimeUnit.SECONDS)) {
        log.warn("gRPC channel did not terminate gracefully, forcing shutdown");
        channel.shutdownNow();
        channel.awaitTermination(timeoutSeconds, TimeUnit.SECONDS);
      }
    } catch (InterruptedException e) {
      log.warn("Interrupted while waiting for gRPC channel shutdown", e);
      channel.shutdownNow();
      Thread.currentThread().interrupt();
    }
  }
}
