package com.catnib.poc.tm.grpc;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.grpc.GrpcServerNames;
import io.grpc.Server;
import io.grpc.inprocess.InProcessServerBuilder;
import jakarta.annotation.PreDestroy;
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
 * @see GrpcServerNames#TM_SERVICE
 */
@Component
@Conditional(DesktopCondition.class)
public class InProcessGrpcServerRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InProcessGrpcServerRunner.class);

    private final TmHelloServiceImpl helloService;
    private @Nullable Server server;

    public InProcessGrpcServerRunner(TmHelloServiceImpl helloService) {
        this.helloService = helloService;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        server =
                InProcessServerBuilder.forName(GrpcServerNames.TM_SERVICE)
                        .directExecutor()
                        .addService(helloService)
                        .build()
                        .start();
        log.info("In-process gRPC server started with name: {}", GrpcServerNames.TM_SERVICE);
    }

    @PreDestroy
    public void shutdown() {
        if (server != null) {
            log.info("Shutting down in-process gRPC server: {}", GrpcServerNames.TM_SERVICE);
            server.shutdown();
        }
    }
}
