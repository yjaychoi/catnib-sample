package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.catnib.poc.platform.security.DesktopSecurityFilter;
import java.io.BufferedReader;
import java.io.StringReader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("Desktop Secret Negotiation")
class DesktopSecretNegotiatorTest {

  private static final String TEST_SECRET =
      "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

  @SuppressWarnings("NullAway.Init")
  @Mock
  private DesktopSecurityFilter securityFilter;

  @Test
  void onApplicationReady_isNonBlocking_andDoesNotSignalReadyBeforeSecret() throws Exception {
    TestTasks tasks = new TestTasks();
    AtomicInteger readySignals = new AtomicInteger();
    DesktopSecretNegotiator negotiator =
        new DesktopSecretNegotiator(
            securityFilter,
            5,
            () -> new BufferedReader(new StringReader("")),
            readySignals::incrementAndGet,
            tasks.executor(),
            tasks.scheduler());
    try {
      long startNanos = System.nanoTime();
      negotiator.onApplicationReady();
      long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

      assertThat(elapsedMillis).isLessThan(250L);
      Thread.sleep(100L);
      assertThat(readySignals.get()).isZero();
      verifyNoInteractions(securityFilter);
    } finally {
      shutdown(negotiator, tasks);
    }
  }

  @Test
  void validSecret_setsExpectedSecret_andSignalsReady() {
    TestTasks tasks = new TestTasks();
    AtomicInteger readySignals = new AtomicInteger();
    DesktopSecretNegotiator negotiator =
        spy(
            new DesktopSecretNegotiator(
                securityFilter,
                5,
                () -> new BufferedReader(new StringReader("SECRET:" + TEST_SECRET + "\n")),
                readySignals::incrementAndGet,
                tasks.executor(),
                tasks.scheduler()));
    try {
      negotiator.onApplicationReady();

      verify(securityFilter, timeout(1_000)).setExpectedSecret(TEST_SECRET);
      verify(negotiator, timeout(1_000)).onSecretReceived(TEST_SECRET.length());
      verify(negotiator, after(200).never()).onSecretTimeout();
      assertThat(awaitValue(readySignals, 1_000)).isEqualTo(1);
    } finally {
      shutdown(negotiator, tasks);
    }
  }

  @Test
  void malformedSecret_isRejected_untilValidSecretArrives() {
    TestTasks tasks = new TestTasks();
    AtomicInteger readySignals = new AtomicInteger();
    DesktopSecretNegotiator negotiator =
        spy(
            new DesktopSecretNegotiator(
                securityFilter,
                5,
                () ->
                    new BufferedReader(
                        new StringReader(
                            "SECRET:dev-mode\nSECRET:ABCDEF0123456789abcdef0123456789abcdef0123456789abcdef0123456789\nSECRET:"
                                + TEST_SECRET
                                + "\n")),
                readySignals::incrementAndGet,
                tasks.executor(),
                tasks.scheduler()));
    try {
      negotiator.onApplicationReady();

      verify(negotiator, timeout(1_000).times(2)).onMalformedSecret(anyInt());
      verify(securityFilter, timeout(1_000)).setExpectedSecret(TEST_SECRET);
      assertThat(awaitValue(readySignals, 1_000)).isEqualTo(1);
    } finally {
      shutdown(negotiator, tasks);
    }
  }

  @Test
  void timeoutWithoutValidSecret_triggersWarning_andNeverSignalsReady() {
    TestTasks tasks = new TestTasks();
    AtomicInteger readySignals = new AtomicInteger();
    DesktopSecretNegotiator negotiator =
        spy(
            new DesktopSecretNegotiator(
                securityFilter,
                0,
                () -> new BufferedReader(new StringReader("SECRET:dev-mode\n")),
                readySignals::incrementAndGet,
                tasks.executor(),
                tasks.scheduler()));
    try {
      negotiator.onApplicationReady();

      verify(negotiator, timeout(1_000)).onMalformedSecret(anyInt());
      verify(negotiator, timeout(1_000)).onSecretTimeout();
      verify(securityFilter, never()).setExpectedSecret(anyString());
      assertThat(readySignals.get()).isZero();
    } finally {
      shutdown(negotiator, tasks);
    }
  }

  @Test
  void getExpectedSecret_delegatesToDesktopSecurityFilter() {
    TestTasks tasks = new TestTasks();
    DesktopSecretNegotiator negotiator =
        new DesktopSecretNegotiator(
            securityFilter,
            5,
            () -> new BufferedReader(new StringReader("")),
            () -> {},
            tasks.executor(),
            tasks.scheduler());
    try {
      when(securityFilter.getExpectedSecret()).thenReturn(TEST_SECRET);

      assertThat(negotiator.getExpectedSecret()).isEqualTo(TEST_SECRET);
      verify(securityFilter).getExpectedSecret();
    } finally {
      shutdown(negotiator, tasks);
    }
  }

  private void shutdown(DesktopSecretNegotiator negotiator, TestTasks tasks) {
    negotiator.shutdownTimeoutMonitoring();
    tasks.executor().shutdownNow();
    tasks.scheduler().shutdownNow();
  }

  private int awaitValue(AtomicInteger value, long timeoutMillis) {
    long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
    while (System.nanoTime() < deadline) {
      int current = value.get();
      if (current > 0) {
        return current;
      }
      try {
        Thread.sleep(10L);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        break;
      }
    }
    return value.get();
  }

  private record TestTasks(ExecutorService executor, ScheduledExecutorService scheduler) {
    TestTasks() {
      this(Executors.newSingleThreadExecutor(), Executors.newSingleThreadScheduledExecutor());
    }
  }
}
