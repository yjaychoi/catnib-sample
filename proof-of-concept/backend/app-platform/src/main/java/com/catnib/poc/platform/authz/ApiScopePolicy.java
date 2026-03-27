package com.catnib.poc.platform.authz;

import com.catnib.poc.platform.Authorities;
import java.util.Collection;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;

/** Coarse API-entry scope policy (separate from final resource authorization). */
public final class ApiScopePolicy {

  public static final Set<String> READ_SCOPES =
      Set.of(
          Authorities.SCOPE_READ,
          Authorities.SCOPE_WRITE,
          Authorities.SCOPE_ADMIN,
          Authorities.SCOPE_SYSTEM);
  public static final Set<String> WRITE_SCOPES =
      Set.of(Authorities.SCOPE_WRITE, Authorities.SCOPE_ADMIN, Authorities.SCOPE_SYSTEM);
  public static final Set<String> ADMIN_SCOPES =
      Set.of(Authorities.SCOPE_ADMIN, Authorities.SCOPE_SYSTEM);

  private ApiScopePolicy() {
    // Utility class
  }

  public static boolean hasReadScope(@Nullable Authentication authentication) {
    return hasAny(authentication, READ_SCOPES);
  }

  public static boolean hasWriteScope(@Nullable Authentication authentication) {
    return hasAny(authentication, WRITE_SCOPES);
  }

  public static boolean hasAdminScope(@Nullable Authentication authentication) {
    return hasAny(authentication, ADMIN_SCOPES);
  }

  public static boolean hasReadScope(Collection<String> authorityNames) {
    return hasAny(authorityNames, READ_SCOPES);
  }

  public static boolean hasWriteScope(Collection<String> authorityNames) {
    return hasAny(authorityNames, WRITE_SCOPES);
  }

  public static boolean hasAdminScope(Collection<String> authorityNames) {
    return hasAny(authorityNames, ADMIN_SCOPES);
  }

  private static boolean hasAny(@Nullable Authentication authentication, Set<String> required) {
    if (authentication == null || !authentication.isAuthenticated()) {
      return false;
    }
    return authentication.getAuthorities().stream()
        .map(authority -> authority.getAuthority())
        .anyMatch(required::contains);
  }

  private static boolean hasAny(Collection<String> authorities, Set<String> required) {
    return authorities.stream().anyMatch(required::contains);
  }
}
