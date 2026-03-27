package com.catnib.poc.platform.grpc;

import java.time.Duration;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for gRPC client/server behavior.
 *
 * <p>Provides configurable timeouts for:
 *
 * <ul>
 *   <li>{@code deadlineDefault} - Default deadline for blocking gRPC calls (applied via
 *       withDeadlineAfter)
 *   <li>{@code shutdownTimeout} - Timeout for graceful shutdown of channels and servers
 *   <li>{@code desktopExecutor} - Bounded in-process gRPC executor settings for desktop profile
 * </ul>
 *
 * <p>Configuration example:
 *
 * <pre>
 * catnib:
 *   grpc:
 *     deadline-default: 5s
 *     shutdown-timeout: 5s
 *     desktop-executor:
 *       core-pool-size: 2
 *       max-pool-size: 6
 *       queue-capacity: 256
 *       keep-alive: 30s
 *       allow-core-timeout: true
 *       rejection-policy: ABORT
 * </pre>
 */
@ConfigurationProperties(prefix = "catnib.grpc")
public record GrpcProperties(
    @Nullable Duration deadlineDefault,
    @Nullable Duration shutdownTimeout,
    @Nullable DesktopExecutorProperties desktopExecutor) {

  /** Default deadline for gRPC calls: 5 seconds. */
  public static final Duration DEFAULT_DEADLINE = Duration.ofSeconds(5);

  /** Default shutdown timeout: 5 seconds. */
  public static final Duration DEFAULT_SHUTDOWN_TIMEOUT = Duration.ofSeconds(5);

  /** Default desktop executor settings for entry-level 2020 hardware baseline. */
  public static final DesktopExecutorProperties DEFAULT_DESKTOP_EXECUTOR =
      new DesktopExecutorProperties(2, 6, 256, Duration.ofSeconds(30), true, RejectionPolicy.ABORT);

  /**
   * Returns the deadline for gRPC calls, falling back to the default if not configured.
   *
   * @return the configured deadline, or {@link #DEFAULT_DEADLINE} if null
   */
  public Duration getDeadlineDefault() {
    return deadlineDefault != null ? deadlineDefault : DEFAULT_DEADLINE;
  }

  /**
   * Returns the shutdown timeout, falling back to the default if not configured.
   *
   * @return the configured shutdown timeout, or {@link #DEFAULT_SHUTDOWN_TIMEOUT} if null
   */
  public Duration getShutdownTimeout() {
    return shutdownTimeout != null ? shutdownTimeout : DEFAULT_SHUTDOWN_TIMEOUT;
  }

  /**
   * Returns desktop gRPC executor settings, falling back to defaults when not configured.
   *
   * @return bounded desktop executor settings
   */
  public DesktopExecutorProperties getDesktopExecutor() {
    return desktopExecutor != null ? desktopExecutor : DEFAULT_DESKTOP_EXECUTOR;
  }

  /** Rejection policies for bounded desktop gRPC executor saturation. */
  public enum RejectionPolicy {
    ABORT,
    CALLER_RUNS
  }

  /** Typed configuration for desktop in-process gRPC executor. */
  public record DesktopExecutorProperties(
      @Nullable Integer corePoolSize,
      @Nullable Integer maxPoolSize,
      @Nullable Integer queueCapacity,
      @Nullable Duration keepAlive,
      @Nullable Boolean allowCoreTimeout,
      @Nullable RejectionPolicy rejectionPolicy) {

    public int getCorePoolSize() {
      return positiveOrDefault(corePoolSize, DEFAULT_DESKTOP_EXECUTOR.corePoolSize);
    }

    public int getMaxPoolSize() {
      return positiveOrDefault(maxPoolSize, DEFAULT_DESKTOP_EXECUTOR.maxPoolSize);
    }

    public int getQueueCapacity() {
      return positiveOrDefault(queueCapacity, DEFAULT_DESKTOP_EXECUTOR.queueCapacity);
    }

    public Duration getKeepAlive() {
      if (keepAlive == null) {
        return nonNull(DEFAULT_DESKTOP_EXECUTOR.keepAlive);
      }
      if (keepAlive.isNegative() || keepAlive.isZero()) {
        throw new IllegalArgumentException("catnib.grpc.desktop-executor.keep-alive must be > 0");
      }
      return keepAlive;
    }

    public boolean isAllowCoreTimeout() {
      return allowCoreTimeout != null
          ? allowCoreTimeout
          : nonNull(DEFAULT_DESKTOP_EXECUTOR.allowCoreTimeout);
    }

    public RejectionPolicy getRejectionPolicy() {
      return rejectionPolicy != null
          ? rejectionPolicy
          : nonNull(DEFAULT_DESKTOP_EXECUTOR.rejectionPolicy);
    }

    private static int positiveOrDefault(@Nullable Integer value, @Nullable Integer fallback) {
      if (value == null) {
        return nonNull(fallback);
      }
      if (value <= 0) {
        throw new IllegalArgumentException("gRPC desktop executor numeric settings must be > 0");
      }
      return value;
    }
  }

  private static <T> @NonNull T nonNull(@Nullable T value) {
    if (value == null) {
      throw new IllegalStateException("unexpected null default for gRPC properties");
    }
    return value;
  }
}
