package com.catnib.poc.documentio.infrastructure.grpc;

import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.grpc.GrpcInterceptors;
import com.catnib.poc.platform.grpc.GrpcProperties;
import com.catnib.poc.platform.grpc.InProcessServerNameProvider;
import com.catnib.poc.platform.grpc.TenantContextServerInterceptor;
import io.grpc.BindableService;
import io.grpc.Server;
import io.grpc.inprocess.InProcessServerBuilder;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

/** In-process gRPC server runner for document-io-service in desktop mode. */
@Component
@Conditional(DesktopCondition.class)
@EnableConfigurationProperties(GrpcProperties.class)
public class InProcessGrpcServerRunner implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(InProcessGrpcServerRunner.class);
  private static final String DOCUMENT_IO_GRPC_API_PACKAGE = "com.catnib.poc.documentio.api.grpc.";

  private final List<BindableService> grpcServices;
  private final GrpcProperties properties;
  private final InProcessServerNameProvider nameProvider;
  private final TenantContextServerInterceptor tenantInterceptor;
  private final DocumentIoRequestValidationInterceptor requestValidationInterceptor;
  private final Executor grpcExecutor;
  private @Nullable Server server;

  public InProcessGrpcServerRunner(
      List<BindableService> grpcServices,
      GrpcProperties properties,
      InProcessServerNameProvider nameProvider,
      TenantContextServerInterceptor tenantInterceptor,
      DocumentIoRequestValidationInterceptor requestValidationInterceptor,
      @Qualifier("grpcExecutor") Executor grpcExecutor) {
    this.grpcServices = grpcServices;
    this.properties = properties;
    this.nameProvider = nameProvider;
    this.tenantInterceptor = tenantInterceptor;
    this.requestValidationInterceptor = requestValidationInterceptor;
    this.grpcExecutor = grpcExecutor;
  }

  @Override
  public void run(ApplicationArguments args) throws Exception {
    String serverName = nameProvider.getDocumentIoServerName();
    InProcessServerBuilder builder =
        InProcessServerBuilder.forName(serverName).executor(grpcExecutor);
    List<BindableService> services = moduleGrpcServices();
    for (BindableService service : services) {
      builder.addService(
          GrpcInterceptors.interceptOrdered(
              service.bindService(), List.of(tenantInterceptor, requestValidationInterceptor)));
    }
    server = builder.build().start();
    log.info(
        "Document IO in-process gRPC server started with name: {} and {} services",
        serverName,
        services.size());
  }

  @PreDestroy
  public void shutdown() {
    if (server != null) {
      String serverName = nameProvider.getDocumentIoServerName();
      log.info("Shutting down document-io in-process gRPC server: {}", serverName);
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
