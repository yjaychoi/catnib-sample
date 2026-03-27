package com.catnib.poc.desktop.config;

import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.security.DesktopSecurityFilter;
import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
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
 * <p>Timeout warnings are non-blocking. Strict desktop auth still fails closed at REST/WebSocket
 * boundaries until a secret is negotiated or tooling explicitly opts into permissive mode.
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
  private static final Pattern SECRET_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

  private final int secretTimeoutSeconds;
  private final DesktopSecurityFilter securityFilter;
  private final Supplier<BufferedReader> readerSupplier;
  private final Runnable readySignal;
  private final ExecutorService secretReadExecutor;
  private final ScheduledExecutorService timeoutScheduler;

  private final AtomicBoolean secretReceived = new AtomicBoolean(false);
  private volatile @Nullable Future<?> secretReadTask;
  private volatile @Nullable ScheduledFuture<?> timeoutTask;

  @Autowired
  public DesktopSecretNegotiator(
      DesktopSecurityFilter securityFilter,
      @Value("${catnib.desktop.secret-timeout-seconds:5}") int secretTimeoutSeconds,
      @Qualifier(DesktopSecretNegotiationTaskConfig.SECRET_READ_EXECUTOR_BEAN)
          ExecutorService secretReadExecutor,
      @Qualifier(DesktopSecretNegotiationTaskConfig.SECRET_TIMEOUT_SCHEDULER_BEAN)
          ScheduledExecutorService timeoutScheduler) {
    this(
        securityFilter,
        secretTimeoutSeconds,
        () -> new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)),
        DesktopSecretNegotiator::emitReadySignal,
        secretReadExecutor,
        timeoutScheduler);
  }

  DesktopSecretNegotiator(
      DesktopSecurityFilter securityFilter,
      int secretTimeoutSeconds,
      Supplier<BufferedReader> readerSupplier,
      Runnable readySignal,
      ExecutorService secretReadExecutor,
      ScheduledExecutorService timeoutScheduler) {
    this.securityFilter = securityFilter;
    this.secretTimeoutSeconds = secretTimeoutSeconds;
    this.readerSupplier = readerSupplier;
    this.readySignal = readySignal;
    this.secretReadExecutor = secretReadExecutor;
    this.timeoutScheduler = timeoutScheduler;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onApplicationReady() {
    log.info(
        "Desktop bundle started, waiting for secret from Electron (timeout: {}s)",
        secretTimeoutSeconds);

    scheduleTimeoutWarning();
    secretReadTask = secretReadExecutor.submit(this::readSecretFromStdin);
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
        if (!line.startsWith(SECRET_PREFIX)) {
          continue;
        }
        String secret = line.substring(SECRET_PREFIX.length());
        if (!isValidSecret(secret)) {
          onMalformedSecret(secret.length());
          continue;
        }
        securityFilter.setExpectedSecret(secret);
        secretReceived.set(true);
        cancelTimeoutWarning();
        onSecretReceived(secret.length());
        readySignal.run();
        return;
      }
    } catch (IOException e) {
      onSecretReadError(e);
    }
  }

  @PreDestroy
  void shutdownTimeoutMonitoring() {
    cancelTimeoutWarning();
    Future<?> task = secretReadTask;
    if (task != null) {
      task.cancel(true);
    }
  }

  void onSecretReceived(int length) {
    log.info("Received secret from Electron ({} chars)", length);
  }

  void onMalformedSecret(int length) {
    log.warn(
        "Rejected malformed desktop secret from stdin (expected 64 lowercase hex chars, got {} chars)",
        length);
  }

  void onSecretTimeout() {
    log.warn(
        "No secret received within {}s - desktop auth remains unavailable until a secret is negotiated or permissive mode is enabled explicitly",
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

  private static void emitReadySignal() {
    System.out.println("READY");
    System.out.flush();
  }

  private boolean isValidSecret(String secret) {
    return SECRET_PATTERN.matcher(secret).matches();
  }
}
