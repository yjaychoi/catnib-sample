package com.catnib.poc.realtime.event;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Configuration for realtime translation-unit fan-out durability. */
@Validated
@ConfigurationProperties(prefix = "catnib.realtime.fanout")
public class TranslationUnitFanoutProperties {

  private boolean enabled = true;

  @Min(1)
  private int maxAttempts = 3;

  @NotNull private Duration initialBackoff = Duration.ofMillis(250);

  @NotNull private Duration maxBackoff = Duration.ofSeconds(5);

  @DecimalMin("1.0")
  private double multiplier = 2.0d;

  private boolean dlqEnabled = true;

  @PositiveOrZero private int maxInflightRetries = 256;

  @Min(1)
  private int retrySchedulerPoolSize = 2;

  @NotNull private Duration retrySchedulerShutdownTimeout = Duration.ofSeconds(5);

  @NotNull
  private Path desktopDeadLetterPath =
      Path.of(System.getProperty("user.home"), ".catnib-poc", "realtime-fanout-dead-letter.jsonl");

  @Positive private long desktopDeadLetterMaxBytes = 1_048_576L;

  @Positive private int desktopDeadLetterMaxRecords = 1_000;

  @AssertTrue(message = "catnib.realtime.fanout.max-backoff must be >= initial-backoff")
  boolean isBackoffRangeValid() {
    if (initialBackoff == null || maxBackoff == null) {
      return true;
    }
    return maxBackoff.compareTo(initialBackoff) >= 0;
  }

  @AssertTrue(message = "catnib.realtime.fanout.initial-backoff must be > 0")
  boolean isInitialBackoffPositive() {
    if (initialBackoff == null) {
      return true;
    }
    return !initialBackoff.isNegative() && !initialBackoff.isZero();
  }

  @AssertTrue(message = "catnib.realtime.fanout.max-backoff must be > 0")
  boolean isMaxBackoffPositive() {
    if (maxBackoff == null) {
      return true;
    }
    return !maxBackoff.isNegative() && !maxBackoff.isZero();
  }

  @AssertTrue(message = "catnib.realtime.fanout.retry-scheduler-shutdown-timeout must be > 0")
  boolean isRetrySchedulerShutdownTimeoutPositive() {
    if (retrySchedulerShutdownTimeout == null) {
      return true;
    }
    return !retrySchedulerShutdownTimeout.isNegative() && !retrySchedulerShutdownTimeout.isZero();
  }

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public int getMaxAttempts() {
    return maxAttempts;
  }

  public void setMaxAttempts(int maxAttempts) {
    this.maxAttempts = maxAttempts;
  }

  public Duration getInitialBackoff() {
    return initialBackoff;
  }

  public void setInitialBackoff(Duration initialBackoff) {
    this.initialBackoff = initialBackoff;
  }

  public Duration getMaxBackoff() {
    return maxBackoff;
  }

  public void setMaxBackoff(Duration maxBackoff) {
    this.maxBackoff = maxBackoff;
  }

  public double getMultiplier() {
    return multiplier;
  }

  public void setMultiplier(double multiplier) {
    this.multiplier = multiplier;
  }

  public boolean isDlqEnabled() {
    return dlqEnabled;
  }

  public void setDlqEnabled(boolean dlqEnabled) {
    this.dlqEnabled = dlqEnabled;
  }

  public int getMaxInflightRetries() {
    return maxInflightRetries;
  }

  public void setMaxInflightRetries(int maxInflightRetries) {
    this.maxInflightRetries = maxInflightRetries;
  }

  public int getRetrySchedulerPoolSize() {
    return retrySchedulerPoolSize;
  }

  public void setRetrySchedulerPoolSize(int retrySchedulerPoolSize) {
    this.retrySchedulerPoolSize = retrySchedulerPoolSize;
  }

  public Duration getRetrySchedulerShutdownTimeout() {
    return retrySchedulerShutdownTimeout;
  }

  public void setRetrySchedulerShutdownTimeout(Duration retrySchedulerShutdownTimeout) {
    this.retrySchedulerShutdownTimeout = retrySchedulerShutdownTimeout;
  }

  public Path getDesktopDeadLetterPath() {
    return desktopDeadLetterPath;
  }

  public void setDesktopDeadLetterPath(Path desktopDeadLetterPath) {
    this.desktopDeadLetterPath = desktopDeadLetterPath;
  }

  public long getDesktopDeadLetterMaxBytes() {
    return desktopDeadLetterMaxBytes;
  }

  public void setDesktopDeadLetterMaxBytes(long desktopDeadLetterMaxBytes) {
    this.desktopDeadLetterMaxBytes = desktopDeadLetterMaxBytes;
  }

  public int getDesktopDeadLetterMaxRecords() {
    return desktopDeadLetterMaxRecords;
  }

  public void setDesktopDeadLetterMaxRecords(int desktopDeadLetterMaxRecords) {
    this.desktopDeadLetterMaxRecords = desktopDeadLetterMaxRecords;
  }
}
