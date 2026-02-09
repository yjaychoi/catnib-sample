package com.catnib.poc.realtime.infrastructure.grpc;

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

/** gRPC client configuration for communicating with editor-service authorization API. */
@Configuration
@EnableConfigurationProperties(GrpcProperties.class)
public class EditorGrpcClient {

  private static final Logger log = LoggerFactory.getLogger(EditorGrpcClient.class);

  private final ManagedChannel channel;
  private final GrpcProperties properties;

  public EditorGrpcClient(
      Environment environment,
      GrpcProperties properties,
      @Autowired(required = false) @Nullable InProcessServerNameProvider nameProvider,
      @Qualifier("grpcExecutor") @Autowired(required = false) @Nullable Executor grpcExecutor,
      TenantPropagatingClientInterceptor tenantInterceptor,
      @Value("${editor.grpc.host:localhost}") String host,
      @Value("${editor.grpc.port:50053}") int port) {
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
      log.info("Creating in-process gRPC channel to editor-service");
      builder =
          InProcessChannelBuilder.forName(nameProvider.getEditorServerName())
              .executor(grpcExecutor);
    } else {
      log.info("Creating network gRPC channel to editor-service at {}:{}", host, port);
      builder = ManagedChannelBuilder.forAddress(host, port).usePlaintext();
    }
    return builder.intercept(tenantInterceptor).build();
  }

  @Bean("editorAuthorizationCheck")
  public Function<ResourceAccessRequest, AccessResponse> editorAuthorizationCheck() {
    AuthorizationServiceBlockingStub stub = AuthorizationServiceGrpc.newBlockingStub(channel);
    return request ->
        stub.withDeadlineAfter(properties.getDeadlineDefault().toMillis(), TimeUnit.MILLISECONDS)
            .canAccessResource(request);
  }

  @PreDestroy
  public void shutdown() {
    log.info("Shutting down gRPC channel to editor-service");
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
