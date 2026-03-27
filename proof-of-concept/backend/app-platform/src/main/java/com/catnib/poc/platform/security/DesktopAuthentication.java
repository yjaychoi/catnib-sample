package com.catnib.poc.platform.security;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.UserIds;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * Authentication token for desktop mode that represents the implicit local user.
 *
 * <p>In desktop mode, there is no external authentication—the local user has full access to all
 * resources. This authentication provides the default tenant and user IDs.
 */
public class DesktopAuthentication implements Authentication {

  private boolean authenticated = true;

  public UUID getUserId() {
    return UserIds.DEFAULT_USER;
  }

  public UUID getTenantId() {
    return TenantIds.DEFAULT_TENANT;
  }

  @Override
  public Collection<? extends GrantedAuthority> getAuthorities() {
    return List.of(
        new SimpleGrantedAuthority(Authorities.SCOPE_READ),
        new SimpleGrantedAuthority(Authorities.SCOPE_WRITE),
        new SimpleGrantedAuthority(Authorities.SCOPE_ADMIN));
  }

  @Override
  public @Nullable Object getCredentials() {
    return null;
  }

  @Override
  public @Nullable Object getDetails() {
    return null;
  }

  @Override
  public Object getPrincipal() {
    return "desktop-user";
  }

  @Override
  public boolean isAuthenticated() {
    return authenticated;
  }

  @Override
  public void setAuthenticated(boolean isAuthenticated) {
    this.authenticated = isAuthenticated;
  }

  @Override
  public String getName() {
    return "desktop-user";
  }
}
