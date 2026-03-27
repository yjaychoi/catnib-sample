package com.catnib.poc.platform.test;

import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;

/** Records whether public OpenAPI requests observed authenticated principal or tenant context. */
public final class OpenApiRequestContextProbe {

  private final AtomicReference<@Nullable Observation> latestObservation = new AtomicReference<>();

  public void reset() {
    latestObservation.set(null);
  }

  public void record(
      String requestPath, @Nullable Authentication authentication, boolean tenantContextPresent) {
    boolean authenticatedPrincipalPresent =
        authentication != null && !(authentication instanceof AnonymousAuthenticationToken);
    latestObservation.set(
        new Observation(requestPath, authenticatedPrincipalPresent, tenantContextPresent));
  }

  public Observation latestObservation() {
    @Nullable Observation observation = latestObservation.get();
    if (observation == null) {
      throw new IllegalStateException("Expected an OpenAPI request observation");
    }
    return observation;
  }

  /** Probe result captured for a single OpenAPI request. */
  public record Observation(
      String requestPath, boolean authenticatedPrincipalPresent, boolean tenantContextPresent) {}
}
