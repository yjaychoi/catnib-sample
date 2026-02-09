package com.catnib.poc.tm.infrastructure.grpc;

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

/**
 * In-process gRPC server runner for desktop mode.
 *
 * <p>Uses gRPC's in-process transport to enable same-JVM communication without opening network
 * ports. The server is identified by a name that clients use to connect.
 *
 * <p>Automatically registers all {@link BindableService} beans from the application context,
 * allowing multiple gRPC API handlers to be served.
 *
 * <p><b>Note on {@code directExecutor()}:</b> This runner uses {@link
 * InProcessServerBuilder#directExecutor()}, which means gRPC callbacks run inline on the calling
 * thread. This is appropriate for the desktop environment where all services run in the same JVM,
 * but gRPC handlers <b>must not perform blocking I/O</b> or the calling thread will be blocked.
 *
 * <p>Uses {@link GrpcProperties#getShutdownTimeout()} for graceful shutdown.
 *
 * @see InProcessServerNameProvider
 * @see GrpcProperties
 */
@Component
@Conditional(DesktopCondition.class)
@EnableConfigurationProperties(GrpcProperties.class)
public class InProcessGrpcServerRunner implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(InProcessGrpcServerRunner.class);
  private static final String TM_GRPC_API_PACKAGE = "com.catnib.poc.tm.api.grpc.";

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
    String serverName = nameProvider.getTmServerName();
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
        "In-process gRPC server started with name: {} and {} TM services",
        serverName,
        services.size());
  }

  @PreDestroy
  public void shutdown() {
    if (server != null) {
      String serverName = nameProvider.getTmServerName();
      log.info("Shutting down in-process gRPC server: {}", serverName);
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
