package com.catnib.poc.platform.test;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/** Small bounded polling helper for tests that must wait on observable external state. */
public final class Eventually {

  private Eventually() {}

  public static void awaitAsserted(
      Duration timeout, Duration pollInterval, CheckedRunnable assertion) throws Exception {
    Objects.requireNonNull(assertion, "assertion");
    long deadlineNanos = System.nanoTime() + timeout.toNanos();
    Throwable lastFailure = null;
    while (System.nanoTime() <= deadlineNanos) {
      try {
        assertion.run();
        return;
      } catch (AssertionError | RuntimeException e) {
        lastFailure = e;
      }
      sleep(pollInterval);
    }
    if (lastFailure instanceof AssertionError assertionError) {
      throw assertionError;
    }
    if (lastFailure instanceof RuntimeException runtimeException) {
      throw runtimeException;
    }
    throw new AssertionError("Condition was not satisfied within " + timeout);
  }

  public static <T> T awaitValue(
      Duration timeout, Duration pollInterval, CheckedSupplier<Optional<T>> supplier)
      throws Exception {
    Objects.requireNonNull(supplier, "supplier");
    long deadlineNanos = System.nanoTime() + timeout.toNanos();
    Throwable lastFailure = null;
    while (System.nanoTime() <= deadlineNanos) {
      try {
        Optional<T> value = supplier.get();
        if (value.isPresent()) {
          return value.orElseThrow();
        }
        lastFailure = null;
      } catch (RuntimeException e) {
        lastFailure = e;
      }
      sleep(pollInterval);
    }
    AssertionError timeoutFailure = new AssertionError("Value was not observed within " + timeout);
    if (lastFailure != null) {
      timeoutFailure.initCause(lastFailure);
    }
    throw timeoutFailure;
  }

  private static void sleep(Duration pollInterval) throws InterruptedException {
    long sleepMillis = Math.max(1L, pollInterval.toMillis());
    Thread.sleep(sleepMillis);
  }

  @FunctionalInterface
  public interface CheckedRunnable {
    void run() throws Exception;
  }

  @FunctionalInterface
  public interface CheckedSupplier<T> {
    T get() throws Exception;
  }
}
