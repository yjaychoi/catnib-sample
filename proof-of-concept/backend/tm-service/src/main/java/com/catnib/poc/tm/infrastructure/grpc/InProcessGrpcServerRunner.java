package com.catnib.poc.tm.infrastructure.grpc;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.grpc.GrpcServerNames;
import io.grpc.BindableService;
import io.grpc.Server;
import io.grpc.inprocess.InProcessServerBuilder;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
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
 * @see GrpcServerNames#TM_SERVICE
 */
@Component
@Conditional(DesktopCondition.class)
public class InProcessGrpcServerRunner implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(InProcessGrpcServerRunner.class);

  private final List<BindableService> grpcServices;
  private @Nullable Server server;

  public InProcessGrpcServerRunner(List<BindableService> grpcServices) {
    this.grpcServices = grpcServices;
  }

  @Override
  public void run(ApplicationArguments args) throws Exception {
    InProcessServerBuilder builder =
        InProcessServerBuilder.forName(GrpcServerNames.TM_SERVICE).directExecutor();
    grpcServices.forEach(builder::addService);
    server = builder.build().start();
    log.info("In-process gRPC server started with name: {}", GrpcServerNames.TM_SERVICE);
  }

  @PreDestroy
  public void shutdown() {
    if (server != null) {
      log.info("Shutting down in-process gRPC server: {}", GrpcServerNames.TM_SERVICE);
      server.shutdown();
      try {
        // Wait for graceful shutdown, then force if necessary
        if (!server.awaitTermination(5, TimeUnit.SECONDS)) {
          log.warn("gRPC server did not terminate gracefully, forcing shutdown");
          server.shutdownNow();
          server.awaitTermination(5, TimeUnit.SECONDS);
        }
      } catch (InterruptedException e) {
        log.warn("Interrupted while waiting for gRPC server shutdown", e);
        server.shutdownNow();
        Thread.currentThread().interrupt();
      }
    }
  }
}
