package com.catnib.poc.common.grpc;

import java.time.Duration;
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
 * </ul>
 *
 * <p>Configuration example:
 *
 * <pre>
 * catnib:
 *   grpc:
 *     deadline-default: 5s
 *     shutdown-timeout: 5s
 * </pre>
 */
@ConfigurationProperties(prefix = "catnib.grpc")
public record GrpcProperties(
    @Nullable Duration deadlineDefault, @Nullable Duration shutdownTimeout) {

  /** Default deadline for gRPC calls: 5 seconds. */
  public static final Duration DEFAULT_DEADLINE = Duration.ofSeconds(5);

  /** Default shutdown timeout: 5 seconds. */
  public static final Duration DEFAULT_SHUTDOWN_TIMEOUT = Duration.ofSeconds(5);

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
}
