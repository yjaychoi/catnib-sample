package com.catnib.poc.documentio.infrastructure.grpc;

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

/** gRPC server runner for document-io-service in SaaS mode. */
@Component
@Conditional(SaasCondition.class)
@EnableConfigurationProperties({GrpcProperties.class, GrpcServerProperties.class})
public class GrpcServerRunner implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(GrpcServerRunner.class);
  private static final String DOCUMENT_IO_GRPC_API_PACKAGE = "com.catnib.poc.documentio.api.grpc.";

  private final List<BindableService> grpcServices;
  private final int port;
  private final GrpcProperties properties;
  private final TenantContextServerInterceptor tenantInterceptor;
  private final DocumentIoRequestValidationInterceptor requestValidationInterceptor;
  private @Nullable Server server;

  public GrpcServerRunner(
      List<BindableService> grpcServices,
      GrpcServerProperties serverProperties,
      GrpcProperties properties,
      TenantContextServerInterceptor tenantInterceptor,
      DocumentIoRequestValidationInterceptor requestValidationInterceptor) {
    this.grpcServices = grpcServices;
    this.port = serverProperties.getServerPort();
    this.properties = properties;
    this.tenantInterceptor = tenantInterceptor;
    this.requestValidationInterceptor = requestValidationInterceptor;
  }

  @Override
  public void run(ApplicationArguments args) throws Exception {
    ServerBuilder<?> builder = ServerBuilder.forPort(port);
    List<BindableService> services = moduleGrpcServices();
    for (BindableService service : services) {
      builder.addService(
          GrpcInterceptors.interceptOrdered(
              service.bindService(), List.of(tenantInterceptor, requestValidationInterceptor)));
    }
    server = builder.build().start();
    log.info("Document IO gRPC server started on port {} with {} services", port, services.size());
  }

  @PreDestroy
  public void shutdown() {
    if (server != null) {
      log.info("Shutting down document-io gRPC server on port {}", port);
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
            .filter(
                service -> service.getClass().getName().startsWith(DOCUMENT_IO_GRPC_API_PACKAGE))
            .toList();
    if (services.isEmpty()) {
      throw new IllegalStateException("No document-io gRPC API services found to bind");
    }
    return services;
  }
}
