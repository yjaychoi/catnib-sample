package com.catnib.poc.editor.infrastructure.grpc;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.grpc.GrpcInterceptors;
import com.catnib.poc.common.grpc.GrpcProperties;
import com.catnib.poc.common.grpc.InProcessServerNameProvider;
import com.catnib.poc.common.grpc.TenantContextServerInterceptor;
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

/** In-process gRPC server runner for editor-service in desktop mode. */
@Component
@Conditional(DesktopCondition.class)
@EnableConfigurationProperties(GrpcProperties.class)
public class InProcessGrpcServerRunner implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(InProcessGrpcServerRunner.class);
  private static final String EDITOR_GRPC_API_PACKAGE = "com.catnib.poc.editor.api.grpc.";

  private final List<BindableService> grpcServices;
  private final GrpcProperties properties;
  private final InProcessServerNameProvider nameProvider;
  private final TenantContextServerInterceptor tenantInterceptor;
  private final AuthorizationRequestValidationInterceptor authzInterceptor;
  private final @Nullable Executor grpcExecutor;
  private @Nullable Server server;

  public InProcessGrpcServerRunner(
      List<BindableService> grpcServices,
      GrpcProperties properties,
      InProcessServerNameProvider nameProvider,
      TenantContextServerInterceptor tenantInterceptor,
      AuthorizationRequestValidationInterceptor authzInterceptor,
      @Qualifier("grpcExecutor") @Nullable Executor grpcExecutor) {
    this.grpcServices = grpcServices;
    this.properties = properties;
    this.nameProvider = nameProvider;
    this.tenantInterceptor = tenantInterceptor;
    this.authzInterceptor = authzInterceptor;
    this.grpcExecutor = grpcExecutor;
  }

  @Override
  public void run(ApplicationArguments args) throws Exception {
    String serverName = nameProvider.getEditorServerName();
    InProcessServerBuilder builder = InProcessServerBuilder.forName(serverName);
    if (grpcExecutor != null) {
      builder.executor(grpcExecutor);
    } else {
      builder.directExecutor();
    }
    List<BindableService> services = moduleGrpcServices();
    for (BindableService service : services) {
      builder.addService(
          GrpcInterceptors.interceptOrdered(
              service.bindService(), List.of(tenantInterceptor, authzInterceptor)));
    }
    server = builder.build().start();
    log.info(
        "Editor in-process gRPC server started with name: {} and {} services",
        serverName,
        services.size());
  }

  @PreDestroy
  public void shutdown() {
    if (server != null) {
      String serverName = nameProvider.getEditorServerName();
      log.info("Shutting down editor in-process gRPC server: {}", serverName);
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
            .filter(service -> service.getClass().getName().startsWith(EDITOR_GRPC_API_PACKAGE))
            .toList();
    if (services.isEmpty()) {
      throw new IllegalStateException("No editor gRPC API services found to bind");
    }
    return services;
  }
}
