package com.catnib.poc.common.authz;

/**
 * Canonical resource actions for authorization decisions.
 *
 * <p>Shared across services so call-site contracts remain stable as authorization storage and
 * policy engines evolve.
 */
public enum ResourceAction {
  READ,
  WRITE,
  DELETE,
  SUBSCRIBE,
  MANAGE_PERMISSIONS
}
