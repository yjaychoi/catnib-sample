package com.catnib.poc.desktop.config;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.security.DesktopSecurityFilter;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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

  private final CountDownLatch negotiationComplete = new CountDownLatch(1);

  public DesktopSecretNegotiator(
      DesktopSecurityFilter securityFilter,
      @Value("${catnib.desktop.secret-timeout-seconds:5}") int secretTimeoutSeconds) {
    this.securityFilter = securityFilter;
    this.secretTimeoutSeconds = secretTimeoutSeconds;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onApplicationReady() {
    log.info(
        "Desktop bundle started, waiting for secret from Electron (timeout: {}s)",
        secretTimeoutSeconds);

    // Start stdin reader thread
    Thread stdinReader = new Thread(this::readSecretFromStdin, "secret-negotiator");
    stdinReader.setDaemon(true);
    stdinReader.start();

    // Wait for negotiation or timeout
    try {
      boolean received = negotiationComplete.await(secretTimeoutSeconds, TimeUnit.SECONDS);
      if (!received) {
        log.warn(
            "No secret received within {}s - running in development mode (no auth required)",
            secretTimeoutSeconds);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      log.warn("Secret negotiation interrupted");
    }

    // Always signal ready to stdout (Electron waits for this)
    System.out.println("READY");
    System.out.flush();
  }

  private void readSecretFromStdin() {
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {

      String line;
      while ((line = reader.readLine()) != null) {
        if (line.startsWith(SECRET_PREFIX)) {
          String secret = line.substring(SECRET_PREFIX.length()).trim();
          if (!secret.isEmpty()) {
            log.info("Received secret from Electron ({} chars)", secret.length());
            securityFilter.setExpectedSecret(secret);
            negotiationComplete.countDown();
            return;
          }
        }
      }
    } catch (IOException e) {
      log.debug("Stdin closed or error reading: {}", e.getMessage());
    }
  }

  /** Returns the expected secret, or null if not yet negotiated. For testing only. */
  public @Nullable String getExpectedSecret() {
    return securityFilter.getExpectedSecret();
  }
}
