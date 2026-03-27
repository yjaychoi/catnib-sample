package com.catnib.poc.tm.infrastructure.grpc;

import com.catnib.poc.platform.SaasCondition;
import com.catnib.poc.platform.grpc.GrpcInterceptors;
import com.catnib.poc.platform.grpc.GrpcProperties;
import com.catnib.poc.platform.grpc.TenantContextServerInterceptor;
import io.grpc.BindableService;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

/**
 * gRPC server runner for SaaS mode. Starts a network-bound gRPC server on the configured port.
 *
 * <p>Automatically registers all {@link BindableService} beans from the application context,
 * allowing multiple gRPC API handlers to be served on a single port.
 *
 * <p>Uses {@link GrpcProperties#getShutdownTimeout()} for graceful shutdown.
 */
@Component
@Conditional(SaasCondition.class)
@EnableConfigurationProperties({GrpcProperties.class, GrpcServerProperties.class})
public class GrpcServerRunner implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(GrpcServerRunner.class);
  private static final String TM_GRPC_API_PACKAGE = "com.catnib.poc.tm.api.grpc.";

  private final List<BindableService> grpcServices;
  private final int port;
  private final GrpcProperties properties;
  private final TenantContextServerInterceptor tenantInterceptor;
  private final AuthorizationRequestValidationInterceptor authzInterceptor;
  private @Nullable Server server;

  public GrpcServerRunner(
      List<BindableService> grpcServices,
      GrpcServerProperties serverProperties,
      GrpcProperties properties,
      TenantContextServerInterceptor tenantInterceptor,
      AuthorizationRequestValidationInterceptor authzInterceptor) {
    this.grpcServices = grpcServices;
    this.port = serverProperties.getServerPort();
    this.properties = properties;
    this.tenantInterceptor = tenantInterceptor;
    this.authzInterceptor = authzInterceptor;
  }

  @Override
  public void run(ApplicationArguments args) throws Exception {
    ServerBuilder<?> builder = ServerBuilder.forPort(port);
    List<BindableService> services = moduleGrpcServices();
    for (BindableService service : services) {
      builder.addService(
          GrpcInterceptors.interceptOrdered(
              service.bindService(), List.of(tenantInterceptor, authzInterceptor)));
    }
    server = builder.build().start();
    log.info("gRPC server started on port {} with {} TM services", port, services.size());
  }

  @PreDestroy
  public void shutdown() {
    if (server != null) {
      log.info("Shutting down gRPC server on port {}", port);
      server.shutdown();
      try {
        long timeoutSeconds = properties.getShutdownTimeout().toSeconds();
        if (!server.awaitTermination(timeoutSeconds, TimeUnit.SECONDS)) {
          log.warn("gRPC server did not terminate gracefully, forcing shutdown");
          server.shutdownNow();
          server.awaitTermination(timeoutSeconds, TimeUnit.SECONDS);
        }
      } catch (InterruptedException e) {
        log.warn("Interrupted while waiting for gRPC server shutdown", e);
        server.shutdownNow();
        Thread.currentThread().interrupt();
      }
    }
  }

  private List<BindableService> moduleGrpcServices() {
    List<BindableService> services =
        grpcServices.stream()
            .filter(service -> service.getClass().getName().startsWith(TM_GRPC_API_PACKAGE))
            .toList();
    if (services.isEmpty()) {
      throw new IllegalStateException("No TM gRPC API services found to bind");
    }
    return services;
  }
}
