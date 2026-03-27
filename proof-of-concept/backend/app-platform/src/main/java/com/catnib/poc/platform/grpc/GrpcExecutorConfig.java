package com.catnib.poc.platform.grpc;

import com.catnib.poc.platform.DesktopCondition;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskRejectedException;

/**
 * Dedicated bounded executor for in-process gRPC in desktop runtime.
 *
 * <p>Avoids unbounded thread growth and surfaces saturation through metrics.
 */
@Configuration
@Conditional(DesktopCondition.class)
public class GrpcExecutorConfig {

  private static final Logger log = LoggerFactory.getLogger(GrpcExecutorConfig.class);

  @Bean(destroyMethod = "shutdownGracefully")
  @Qualifier("grpcExecutor")
  ExecutorService grpcExecutor(GrpcProperties grpcProperties, MeterRegistry meterRegistry) {
    GrpcProperties.DesktopExecutorProperties desktop = grpcProperties.getDesktopExecutor();
    Counter rejectionCounter =
        Counter.builder("catnib.grpc.desktop.executor.rejections")
            .description("Count of rejected tasks in desktop gRPC executor")
            .register(meterRegistry);

    GrpcDesktopExecutor executor =
        new GrpcDesktopExecutor(
            desktop.getCorePoolSize(),
            desktop.getMaxPoolSize(),
            desktop.getKeepAlive().toMillis(),
            new ArrayBlockingQueue<>(desktop.getQueueCapacity()),
            grpcProperties.getShutdownTimeout().toMillis(),
            rejectionHandler(desktop.getRejectionPolicy(), rejectionCounter),
            rejectionCounter);
    executor.allowCoreThreadTimeOut(desktop.isAllowCoreTimeout());

    meterRegistry.gauge(
        "catnib.grpc.desktop.executor.active-threads",
        executor,
        ThreadPoolExecutor::getActiveCount);
    meterRegistry.gauge(
        "catnib.grpc.desktop.executor.queue-depth", executor, e -> e.getQueue().size());
    return executor;
  }

  private RejectedExecutionHandler rejectionHandler(
      GrpcProperties.RejectionPolicy policy, Counter rejectionCounter) {
    return switch (policy) {
      case ABORT ->
          (task, executor) -> {
            rejectionCounter.increment();
            throw new TaskRejectedException(
                "desktop gRPC executor saturated (policy=ABORT): active="
                    + executor.getActiveCount()
                    + ", queued="
                    + executor.getQueue().size()
                    + ", maxPool="
                    + executor.getMaximumPoolSize());
          };
      case CALLER_RUNS ->
          (task, executor) -> {
            rejectionCounter.increment();
            if (!executor.isShutdown()) {
              task.run();
            }
          };
    };
  }

  static final class GrpcDesktopExecutor extends ThreadPoolExecutor {

    private final long shutdownTimeoutMillis;
    private final Counter rejectionCounter;

    GrpcDesktopExecutor(
        int corePoolSize,
        int maximumPoolSize,
        long keepAliveMillis,
        ArrayBlockingQueue<Runnable> workQueue,
        long shutdownTimeoutMillis,
        RejectedExecutionHandler handler,
        Counter rejectionCounter) {
      super(
          corePoolSize,
          maximumPoolSize,
          keepAliveMillis,
          TimeUnit.MILLISECONDS,
          workQueue,
          r -> {
            Thread t = new Thread(r);
            t.setName("grpc-desktop-" + t.threadId());
            t.setDaemon(true);
            return t;
          },
          handler);
      this.shutdownTimeoutMillis = shutdownTimeoutMillis;
      this.rejectionCounter = rejectionCounter;
    }

    @Override
    protected void terminated() {
      log.info(
          "Desktop gRPC executor terminated (completed={}, rejected={})",
          getCompletedTaskCount(),
          rejectionCounter.count());
    }

    @SuppressWarnings("UnusedMethod")
    public void shutdownGracefully() {
      shutdown();
      try {
        if (!awaitTermination(shutdownTimeoutMillis, TimeUnit.MILLISECONDS)) {
          List<Runnable> cancelled = shutdownNow();
          log.warn(
              "Desktop gRPC executor forced shutdown after timeout; cancelled {} queued tasks",
              cancelled.size());
          if (!awaitTermination(shutdownTimeoutMillis, TimeUnit.MILLISECONDS)) {
            log.error("Desktop gRPC executor did not terminate after forced shutdown");
          }
        }
      } catch (InterruptedException ex) {
        log.warn("Interrupted while shutting down desktop gRPC executor", ex);
        shutdownNow();
        Thread.currentThread().interrupt();
      }
    }
  }
}
