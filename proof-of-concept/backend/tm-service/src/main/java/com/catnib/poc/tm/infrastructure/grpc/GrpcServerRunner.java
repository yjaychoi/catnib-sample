package com.catnib.poc.tm.infrastructure.grpc;

import com.catnib.poc.common.SaasCondition;
import io.grpc.BindableService;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import jakarta.annotation.PreDestroy;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

/**
 * gRPC server runner for SaaS mode. Starts a network-bound gRPC server on the configured port.
 *
 * <p>Automatically registers all {@link BindableService} beans from the application context,
 * allowing multiple gRPC API handlers to be served on a single port.
 */
@Component
@Conditional(SaasCondition.class)
public class GrpcServerRunner implements ApplicationRunner {

  private final List<BindableService> grpcServices;
  private final int port;
  private @Nullable Server server;

  public GrpcServerRunner(
      List<BindableService> grpcServices, @Value("${grpc.port:50051}") int port) {
    this.grpcServices = grpcServices;
    this.port = port;
  }

  @Override
  public void run(ApplicationArguments args) throws Exception {
    ServerBuilder<?> builder = ServerBuilder.forPort(port);
    grpcServices.forEach(builder::addService);
    server = builder.build().start();
  }

  @PreDestroy
  public void shutdown() {
    if (server != null) {
      server.shutdown();
    }
  }
}
