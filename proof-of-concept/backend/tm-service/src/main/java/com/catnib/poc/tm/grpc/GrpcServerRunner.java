package com.catnib.poc.tm.grpc;

import com.catnib.poc.common.SaasCondition;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

/**
 * gRPC server runner for SaaS mode.
 * Starts a network-bound gRPC server on the configured port.
 */
@Component
@Conditional(SaasCondition.class)
public class GrpcServerRunner implements ApplicationRunner {

    private final TmHelloServiceImpl helloService;
    private final int port;
    private Server server;

    public GrpcServerRunner(TmHelloServiceImpl helloService,
            @Value("${grpc.port:9091}") int port) {
        this.helloService = helloService;
        this.port = port;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        server = ServerBuilder.forPort(port)
                .addService(helloService)
                .build()
                .start();
    }

    @PreDestroy
    public void shutdown() {
        if (server != null) {
            server.shutdown();
        }
    }
}
