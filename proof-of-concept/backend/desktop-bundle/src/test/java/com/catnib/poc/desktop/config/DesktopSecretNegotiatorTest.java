package com.catnib.poc.desktop.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.catnib.poc.common.security.DesktopSecurityFilter;
import java.io.BufferedReader;
import java.io.StringReader;
import java.util.concurrent.CountDownLatch;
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

  private static final String TEST_SECRET = "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4";

  @SuppressWarnings("NullAway.Init") // Initialized by MockitoExtension
  @Mock
  private DesktopSecurityFilter securityFilter;

  @Test
  void onApplicationReady_isNonBlocking_andSignalsReadyImmediately() {
    ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    AtomicInteger readySignals = new AtomicInteger(0);
    DesktopSecretNegotiator negotiator =
        new DesktopSecretNegotiator(
            securityFilter,
            5,
            () -> new BufferedReader(new StringReader("")),
            () -> readySignals.incrementAndGet(),
            scheduler);
    try {
      long startNanos = System.nanoTime();
      negotiator.onApplicationReady();
      long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

      assertThat(elapsedMillis).isLessThan(250L);
      assertThat(readySignals.get()).isEqualTo(1);
      verifyNoInteractions(securityFilter);
    } finally {
      negotiator.shutdownTimeoutMonitoring();
    }
  }

  @Test
  void readSecretFromStdin_setsExpectedSecret_andCancelsTimeoutWarning() throws Exception {
    ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    CountDownLatch secretApplied = new CountDownLatch(1);
    doAnswer(
            invocation -> {
              secretApplied.countDown();
              return null;
            })
        .when(securityFilter)
        .setExpectedSecret(TEST_SECRET);

    DesktopSecretNegotiator negotiator =
        spy(
            new DesktopSecretNegotiator(
                securityFilter,
                5,
                () -> new BufferedReader(new StringReader("SECRET:" + TEST_SECRET + "\n")),
                () -> {},
                scheduler));
    try {
      negotiator.onApplicationReady();

      assertThat(secretApplied.await(1, TimeUnit.SECONDS)).isTrue();
      verify(negotiator, timeout(1_000)).onSecretReceived(TEST_SECRET.length());
      verify(negotiator, never()).onSecretTimeout();
    } finally {
      negotiator.shutdownTimeoutMonitoring();
    }
  }

  @Test
  void timeoutWithoutSecret_triggersTimeoutWarningAsynchronously() {
    ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    DesktopSecretNegotiator negotiator =
        spy(
            new DesktopSecretNegotiator(
                securityFilter,
                0,
                () -> new BufferedReader(new StringReader("")),
                () -> {},
                scheduler));
    try {
      negotiator.onApplicationReady();

      verify(negotiator, timeout(1_000)).onSecretTimeout();
      verify(securityFilter, never()).setExpectedSecret(anyString());
    } finally {
      negotiator.shutdownTimeoutMonitoring();
    }
  }

  @Test
  void getExpectedSecret_delegatesToDesktopSecurityFilter() {
    ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    DesktopSecretNegotiator negotiator =
        new DesktopSecretNegotiator(
            securityFilter, 5, () -> new BufferedReader(new StringReader("")), () -> {}, scheduler);
    try {
      when(securityFilter.getExpectedSecret()).thenReturn(TEST_SECRET);

      assertThat(negotiator.getExpectedSecret()).isEqualTo(TEST_SECRET);
      verify(securityFilter).getExpectedSecret();
    } finally {
      negotiator.shutdownTimeoutMonitoring();
    }
  }
}
