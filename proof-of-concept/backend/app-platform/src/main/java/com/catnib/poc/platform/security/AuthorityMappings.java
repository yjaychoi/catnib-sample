package com.catnib.poc.platform.security;

import com.catnib.poc.platform.Authorities;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Canonical authority allowlist and claim-mapping helpers. */
public final class AuthorityMappings {

  private static final Map<String, String> RAW_SCOPE_TO_AUTHORITY =
      Map.of(
          "read", Authorities.SCOPE_READ,
          "write", Authorities.SCOPE_WRITE,
          "admin", Authorities.SCOPE_ADMIN,
          "system", Authorities.SCOPE_SYSTEM,
          "anonymous", Authorities.SCOPE_ANONYMOUS);

  private static final Set<String> CANONICAL_AUTHORITIES =
      Set.copyOf(RAW_SCOPE_TO_AUTHORITY.values());

  private AuthorityMappings() {
    // Utility class
  }

  /** Maps JWT `scope`/`scp` claims to canonical `Authorities.SCOPE_*` values. */
  public static List<String> fromJwtClaims(Jwt jwt) {
    LinkedHashSet<String> mapped = new LinkedHashSet<>();
    addMappedScopes(mapped, jwt.getClaims().get("scope"));
    addMappedScopes(mapped, jwt.getClaims().get("scp"));
    return List.copyOf(mapped);
  }

  /** Filters and canonicalizes arbitrary authority strings to allowlisted values only. */
  public static List<String> sanitizeAuthorityNames(Collection<String> authorities) {
    LinkedHashSet<String> sanitized = new LinkedHashSet<>();
    for (String authority : authorities) {
      @Nullable String mapped = canonicalizeAuthority(authority);
      if (mapped != null) {
        sanitized.add(mapped);
      }
    }
    return List.copyOf(sanitized);
  }

  /** Converts canonical authority names to Spring Security authorities. */
  public static List<GrantedAuthority> toGrantedAuthorities(
      Collection<String> canonicalAuthorities) {
    return canonicalAuthorities.stream()
        .map(SimpleGrantedAuthority::new)
        .map(GrantedAuthority.class::cast)
        .toList();
  }

  private static void addMappedScopes(LinkedHashSet<String> out, @Nullable Object claimValue) {
    if (claimValue instanceof String scopes) {
      for (String token : scopes.split("\\s+")) {
        @Nullable String mapped = mapScopeToken(token);
        if (mapped != null) {
          out.add(mapped);
        }
      }
      return;
    }
    if (claimValue instanceof Collection<?> collection) {
      for (Object value : collection) {
        if (value instanceof String token) {
          @Nullable String mapped = mapScopeToken(token);
          if (mapped != null) {
            out.add(mapped);
          }
        }
      }
    }
  }

  private static @Nullable String canonicalizeAuthority(String authority) {
    if (CANONICAL_AUTHORITIES.contains(authority)) {
      return authority;
    }
    if (authority.startsWith("SCOPE_")) {
      String raw = authority.substring("SCOPE_".length());
      return RAW_SCOPE_TO_AUTHORITY.get(raw.toLowerCase(Locale.ROOT));
    }
    return mapScopeToken(authority);
  }

  private static @Nullable String mapScopeToken(String token) {
    if (token.isBlank()) {
      return null;
    }
    return RAW_SCOPE_TO_AUTHORITY.get(token.toLowerCase(Locale.ROOT));
  }

  /** Extracts and canonicalizes authorities from an authentication object. */
  public static List<String> fromAuthenticationAuthorities(
      Collection<? extends GrantedAuthority> authorities) {
    List<String> names = new ArrayList<>(authorities.size());
    for (GrantedAuthority authority : authorities) {
      names.add(authority.getAuthority());
    }
    return sanitizeAuthorityNames(names);
  }
}
