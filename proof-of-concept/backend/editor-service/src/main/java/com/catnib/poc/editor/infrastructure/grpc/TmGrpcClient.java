package com.catnib.poc.editor.infrastructure.grpc;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.grpc.GrpcProperties;
import com.catnib.poc.common.grpc.InProcessServerNameProvider;
import com.catnib.poc.common.grpc.TenantPropagatingClientInterceptor;
import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.AuthorizationServiceGrpc;
import com.catnib.poc.contracts.authz.AuthorizationServiceGrpc.AuthorizationServiceBlockingStub;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.inprocess.InProcessChannelBuilder;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * gRPC client configuration for communicating with the TM service.
 *
 * <p>Manages the lifecycle of the gRPC channel used to communicate with the TM service. Creates the
 * appropriate channel based on the active profile:
 *
 * <ul>
 *   <li>{@code saas} - Network channel to remote TM service
 *   <li>{@code desktop} - In-process channel for same-JVM communication
 * </ul>
 *
 * <p>When gRPC service calls are needed, add {@code @Bean Function<Request, Response>} methods
 * here. Use cases should inject only the Function, not this class directly.
 *
 * <p>Deadlines are applied to all gRPC calls via {@link GrpcProperties#getDeadlineDefault()}.
 *
 * @see GrpcProperties
 * @see InProcessServerNameProvider
 */
@Configuration
@EnableConfigurationProperties(GrpcProperties.class)
public class TmGrpcClient {

  private static final Logger log = LoggerFactory.getLogger(TmGrpcClient.class);

  private final ManagedChannel channel;
  private final GrpcProperties properties;

  /**
   * Creates a new TM gRPC client with appropriate channel for the active profile.
   *
   * @param environment Spring environment for profile detection
   * @param properties gRPC configuration properties for deadlines and timeouts
   * @param nameProvider provider for in-process server name (desktop mode only, may be null)
   * @param host TM service host (SaaS mode only)
   * @param port TM service port (SaaS mode only)
   */
  public TmGrpcClient(
      Environment environment,
      GrpcProperties properties,
      @Autowired(required = false) @Nullable InProcessServerNameProvider nameProvider,
      @Qualifier("grpcExecutor") @Autowired(required = false) @Nullable Executor grpcExecutor,
      TenantPropagatingClientInterceptor tenantInterceptor,
      @Value("${tm.grpc.host:localhost}") String host,
      @Value("${tm.grpc.port:50052}") int port) {
    this.properties = properties;
    this.channel =
        createChannel(environment, nameProvider, grpcExecutor, tenantInterceptor, host, port);
  }

  private ManagedChannel createChannel(
      Environment environment,
      @Nullable InProcessServerNameProvider nameProvider,
      @Nullable Executor grpcExecutor,
      TenantPropagatingClientInterceptor tenantInterceptor,
      String host,
      int port) {
    ManagedChannelBuilder<?> builder;
    if (environment.matchesProfiles(ProfileNames.DESKTOP)) {
      if (nameProvider == null) {
        throw new IllegalStateException(
            "InProcessServerNameProvider is required in desktop profile");
      }
      if (grpcExecutor == null) {
        throw new IllegalStateException("grpcExecutor bean required for desktop profile");
      }
      log.info("Creating in-process gRPC channel to TM service");
      builder =
          InProcessChannelBuilder.forName(nameProvider.getTmServerName()).executor(grpcExecutor);
    } else {
      log.info("Creating network gRPC channel to TM service at {}:{}", host, port);
      builder = ManagedChannelBuilder.forAddress(host, port).usePlaintext();
    }
    return builder.intercept(tenantInterceptor).build();
  }

  /**
   * Provides the function to check resource access via the AuthorizationService.
   *
   * <p>Each call has a deadline applied via {@link GrpcProperties#getDeadlineDefault()}.
   */
  @Bean
  public Function<ResourceAccessRequest, AccessResponse> authorizationCheck() {
    AuthorizationServiceBlockingStub stub = AuthorizationServiceGrpc.newBlockingStub(channel);
    return request ->
        stub.withDeadlineAfter(properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
            .canAccessResource(request);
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
