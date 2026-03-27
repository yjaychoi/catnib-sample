package com.catnib.poc.realtime.infrastructure.grpc;

import com.catnib.poc.contracts.authz.AccessResponse;
import com.catnib.poc.contracts.authz.AuthorizationServiceGrpc;
import com.catnib.poc.contracts.authz.AuthorizationServiceGrpc.AuthorizationServiceBlockingStub;
import com.catnib.poc.contracts.authz.ResourceAccessRequest;
import com.catnib.poc.platform.ProfileNames;
import com.catnib.poc.platform.grpc.GrpcIngressChannelFactory;
import com.catnib.poc.platform.grpc.GrpcProperties;
import com.catnib.poc.platform.grpc.GrpcUpstreamRegistryProperties;
import com.catnib.poc.platform.grpc.InProcessServerNameProvider;
import com.catnib.poc.platform.grpc.TenantPropagatingClientInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.inprocess.InProcessChannelBuilder;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * gRPC client configuration for communicating with TM authorization APIs.
 *
 * <p>Desktop profile uses in-process transport; SaaS profile routes through ingress endpoints.
 */
@Configuration
@EnableConfigurationProperties({GrpcProperties.class, GrpcUpstreamRegistryProperties.class})
public class TmGrpcClient {

  private static final Logger log = LoggerFactory.getLogger(TmGrpcClient.class);

  private final ManagedChannel channel;
  private final GrpcProperties properties;

  public TmGrpcClient(
      Environment environment,
      GrpcProperties properties,
      GrpcUpstreamRegistryProperties upstreamRegistryProperties,
      InProcessServerNameProvider nameProvider,
      @Qualifier("grpcExecutor") ObjectProvider<Executor> grpcExecutorProvider,
      TenantPropagatingClientInterceptor tenantInterceptor,
      GrpcIngressChannelFactory ingressChannelFactory) {
    this.properties = properties;
    this.channel =
        createChannel(
            environment,
            nameProvider,
            grpcExecutorProvider,
            tenantInterceptor,
            ingressChannelFactory,
            upstreamRegistryProperties);
  }

  private ManagedChannel createChannel(
      Environment environment,
      InProcessServerNameProvider nameProvider,
      ObjectProvider<Executor> grpcExecutorProvider,
      TenantPropagatingClientInterceptor tenantInterceptor,
      GrpcIngressChannelFactory ingressChannelFactory,
      GrpcUpstreamRegistryProperties upstreamRegistryProperties) {
    if (environment.matchesProfiles(ProfileNames.DESKTOP)) {
      Executor grpcExecutor = grpcExecutorProvider.getIfAvailable();
      if (grpcExecutor == null) {
        throw new IllegalStateException("grpcExecutor bean required for desktop profile");
      }
      log.info("Creating in-process gRPC channel to TM service");
      return InProcessChannelBuilder.forName(nameProvider.getTmServerName())
          .executor(grpcExecutor)
          .intercept(tenantInterceptor)
          .build();
    }

    return ingressChannelFactory.createChannel(
        "tm-service", upstreamRegistryProperties.resolve("tm", 50052, 50051), tenantInterceptor);
  }

  /**
   * Provides the function to check resource access via the AuthorizationService.
   *
   * <p>Each call has a deadline applied via {@link GrpcProperties#getDeadlineDefault()}.
   */
  @Bean("tmAuthorizationCheck")
  public Function<ResourceAccessRequest, AccessResponse> tmAuthorizationCheck() {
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
