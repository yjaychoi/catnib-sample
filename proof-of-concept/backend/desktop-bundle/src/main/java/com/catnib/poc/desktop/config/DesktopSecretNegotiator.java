package com.catnib.poc.desktop.config;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.security.DesktopSecurityFilter;
import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Negotiates a shared secret with the Electron wrapper via stdin/stdout.
 *
 * <p>Protocol:
 *
 * <ol>
 *   <li>Electron generates a cryptographically random secret (32 bytes hex)
 *   <li>Electron writes "SECRET:{hex}" to JVM stdin
 *   <li>JVM stores secret in {@link DesktopSecurityFilter} and writes "READY" to stdout
 *   <li>All HTTP requests must include X-Catnib-Desktop-Auth header with the secret
 * </ol>
 *
 * <p>Timeout: If no secret is received within the configured timeout, the JVM continues without
 * secret validation (development mode). This allows running the JVM without Electron for testing.
 *
 * <p>This component is disabled by default to avoid blocking stdin in tests/dev mode. Enable with:
 * {@code catnib.desktop.secret-negotiation.enabled=true}
 */
@Component
@Conditional(DesktopCondition.class)
@ConditionalOnProperty(
    name = "catnib.desktop.secret-negotiation.enabled",
    havingValue = "true",
    matchIfMissing = false)
public class DesktopSecretNegotiator {

  private static final Logger log = LoggerFactory.getLogger(DesktopSecretNegotiator.class);
  private static final String SECRET_PREFIX = "SECRET:";

  private final int secretTimeoutSeconds;
  private final DesktopSecurityFilter securityFilter;
  private final Supplier<BufferedReader> readerSupplier;
  private final Runnable readySignal;
  private final ScheduledExecutorService timeoutScheduler;

  private final AtomicBoolean secretReceived = new AtomicBoolean(false);
  private volatile @Nullable ScheduledFuture<?> timeoutTask;

  public DesktopSecretNegotiator(
      DesktopSecurityFilter securityFilter,
      @Value("${catnib.desktop.secret-timeout-seconds:5}") int secretTimeoutSeconds) {
    this(
        securityFilter,
        secretTimeoutSeconds,
        () -> new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)),
        DesktopSecretNegotiator::emitReadySignal,
        createTimeoutScheduler());
  }

  DesktopSecretNegotiator(
      DesktopSecurityFilter securityFilter,
      int secretTimeoutSeconds,
      Supplier<BufferedReader> readerSupplier,
      Runnable readySignal,
      ScheduledExecutorService timeoutScheduler) {
    this.securityFilter = securityFilter;
    this.secretTimeoutSeconds = secretTimeoutSeconds;
    this.readerSupplier = readerSupplier;
    this.readySignal = readySignal;
    this.timeoutScheduler = timeoutScheduler;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onApplicationReady() {
    log.info(
        "Desktop bundle started, waiting for secret from Electron (timeout: {}s)",
        secretTimeoutSeconds);

    scheduleTimeoutWarning();

    // Start stdin reader thread
    Thread stdinReader = new Thread(this::readSecretFromStdin, "secret-negotiator");
    stdinReader.setDaemon(true);
    stdinReader.start();

    // Signal readiness immediately; secret negotiation continues asynchronously.
    readySignal.run();
  }

  private void readSecretFromStdin() {
    BufferedReader reader;
    try {
      reader = readerSupplier.get();
    } catch (RuntimeException e) {
      onSecretReadError(e);
      return;
    }

    try {
      String line;
      while ((line = reader.readLine()) != null) {
        if (line.startsWith(SECRET_PREFIX)) {
          String secret = line.substring(SECRET_PREFIX.length()).trim();
          if (!secret.isEmpty()) {
            securityFilter.setExpectedSecret(secret);
            secretReceived.set(true);
            cancelTimeoutWarning();
            onSecretReceived(secret.length());
            return;
          }
        }
      }
    } catch (IOException e) {
      onSecretReadError(e);
    }
  }

  @PreDestroy
  void shutdownTimeoutMonitoring() {
    cancelTimeoutWarning();
    timeoutScheduler.shutdownNow();
  }

  void onSecretReceived(int length) {
    log.info("Received secret from Electron ({} chars)", length);
  }

  void onSecretTimeout() {
    log.warn(
        "No secret received within {}s - running in development mode (no auth required)",
        secretTimeoutSeconds);
  }

  void onSecretReadError(Exception e) {
    log.warn("Failed reading desktop secret from stdin", e);
  }

  /** Returns the expected secret, or null if not yet negotiated. For testing only. */
  public @Nullable String getExpectedSecret() {
    return securityFilter.getExpectedSecret();
  }

  private void scheduleTimeoutWarning() {
    if (secretTimeoutSeconds <= 0) {
      timeoutTask =
          timeoutScheduler.schedule(this::emitTimeoutWarningIfMissingSecret, 0, TimeUnit.SECONDS);
      return;
    }
    timeoutTask =
        timeoutScheduler.schedule(
            this::emitTimeoutWarningIfMissingSecret, secretTimeoutSeconds, TimeUnit.SECONDS);
  }

  private void emitTimeoutWarningIfMissingSecret() {
    if (!secretReceived.get()) {
      onSecretTimeout();
    }
  }

  private void cancelTimeoutWarning() {
    ScheduledFuture<?> task = timeoutTask;
    if (task != null) {
      task.cancel(false);
    }
  }

  private static ScheduledExecutorService createTimeoutScheduler() {
    return Executors.newSingleThreadScheduledExecutor(
        runnable -> {
          Thread thread = new Thread(runnable, "desktop-secret-negotiation-timeout");
          thread.setDaemon(true);
          return thread;
        });
  }

  private static void emitReadySignal() {
    System.out.println("READY");
    System.out.flush();
  }
}
