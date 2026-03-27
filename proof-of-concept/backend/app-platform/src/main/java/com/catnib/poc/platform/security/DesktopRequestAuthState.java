package com.catnib.poc.platform.security;

import org.jspecify.annotations.Nullable;

/**
 * Minimal desktop request-auth state contract for lower modules.
 *
 * <p>Desktop runtime ownership stays in {@code desktop-bundle}, but lower modules such as {@code
 * realtime-hub} still need read-only access to negotiated desktop auth state during request
 * handling.
 */
public interface DesktopRequestAuthState {

  /** Returns the negotiated strict-mode secret, or {@code null} when none is installed. */
  @Nullable String getExpectedSecret();

  /** Returns whether desktop requests may proceed before strict auth is negotiated. */
  boolean isPermissiveMode();
}
