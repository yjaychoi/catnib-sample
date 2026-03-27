package com.catnib.poc.platform.security;

import java.util.Collection;
import java.util.UUID;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;

/**
 * Internal authentication used for non-HTTP contexts (gRPC, events, jobs).
 *
 * <p>Explicitly carries tenant and user IDs without relying on JWT classes.
 */
public final class InternalPrincipalAuthentication extends AbstractAuthenticationToken {

  private final UUID tenantId;
  private final UUID userId;

  public InternalPrincipalAuthentication(
      UUID tenantId, UUID userId, Collection<? extends GrantedAuthority> authorities) {
    super(authorities);
    this.tenantId = tenantId;
    this.userId = userId;
    setAuthenticated(true);
  }

  public UUID getTenantId() {
    return tenantId;
  }

  public UUID getUserId() {
    return userId;
  }

  @Override
  public Object getPrincipal() {
    return userId;
  }

  @Override
  public Object getCredentials() {
    return "";
  }
}
