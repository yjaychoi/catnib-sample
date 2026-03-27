package com.catnib.poc.platform.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;

class GrpcExecutorConfigTest {

  private final GrpcExecutorConfig config = new GrpcExecutorConfig();

  @Test
  void buildsBoundedExecutorFromProperties() {
    GrpcProperties properties =
        new GrpcProperties(
            Duration.ofSeconds(5),
            Duration.ofSeconds(5),
            new GrpcProperties.DesktopExecutorProperties(
                2, 6, 256, Duration.ofSeconds(30), true, GrpcProperties.RejectionPolicy.ABORT));

    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    ExecutorService executor = config.grpcExecutor(properties, meterRegistry);

    assertThat(executor).isInstanceOf(GrpcExecutorConfig.GrpcDesktopExecutor.class);
    GrpcExecutorConfig.GrpcDesktopExecutor desktopExecutor =
        (GrpcExecutorConfig.GrpcDesktopExecutor) executor;
    assertThat(desktopExecutor.getCorePoolSize()).isEqualTo(2);
    assertThat(desktopExecutor.getMaximumPoolSize()).isEqualTo(6);
    assertThat(desktopExecutor.getQueue().remainingCapacity()).isEqualTo(256);
    assertThat(desktopExecutor.allowsCoreThreadTimeOut()).isTrue();

    desktopExecutor.shutdownGracefully();
    meterRegistry.close();
  }

  @Test
  void incrementsRejectionCounterWhenExecutorSaturates() throws InterruptedException {
    GrpcProperties properties =
        new GrpcProperties(
            Duration.ofSeconds(5),
            Duration.ofMillis(200),
            new GrpcProperties.DesktopExecutorProperties(
                1, 1, 1, Duration.ofSeconds(5), false, GrpcProperties.RejectionPolicy.ABORT));
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    GrpcExecutorConfig.GrpcDesktopExecutor executor =
        (GrpcExecutorConfig.GrpcDesktopExecutor) config.grpcExecutor(properties, meterRegistry);

    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    var runningTask =
        executor.submit(
            () -> {
              started.countDown();
              try {
                release.await(5, TimeUnit.SECONDS);
              } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
              }
            });
    assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(runningTask.isDone()).isFalse();
    var queuedTask = executor.submit(() -> {});
    assertThat(queuedTask.isDone()).isFalse();

    assertThatThrownBy(() -> executor.submit(() -> {}))
        .isInstanceOf(TaskRejectedException.class)
        .hasMessageContaining("executor saturated");
    assertThat(meterRegistry.get("catnib.grpc.desktop.executor.rejections").counter().count())
        .isEqualTo(1d);

    release.countDown();
    executor.shutdownGracefully();
    meterRegistry.close();
  }
}
