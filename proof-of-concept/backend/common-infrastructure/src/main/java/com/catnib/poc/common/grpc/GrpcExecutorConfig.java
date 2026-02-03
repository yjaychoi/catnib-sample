package com.catnib.poc.common.grpc;

import com.catnib.poc.common.DesktopCondition;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

/**
 * Dedicated executor for in-process gRPC in desktop runtime.
 *
 * <p>Avoids same-thread context clobbering when in-process gRPC would otherwise run callbacks on
 * the caller thread.
 */
@Configuration
@Conditional(DesktopCondition.class)
public class GrpcExecutorConfig {

  @Bean(destroyMethod = "shutdown")
  @Qualifier("grpcExecutor")
  ExecutorService grpcExecutor() {
    return Executors.newCachedThreadPool(
        r -> {
          Thread t = new Thread(r);
          t.setName("grpc-desktop-" + t.getId());
          t.setDaemon(true);
          return t;
        });
  }
}
