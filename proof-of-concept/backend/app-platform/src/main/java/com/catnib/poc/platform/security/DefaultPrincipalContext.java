package com.catnib.poc.platform.security;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.rls.TenantContext;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class DefaultPrincipalContext implements PrincipalContext {

  @Override
  public UUID tenantId() {
    UUID tenantId = tenantIdOrNullIfUnauthenticated();
    if (tenantId == null) {
      throw new IllegalStateException(
          "No tenant context. Use PrincipalContext.withPrincipal(), "
              + "withSystemUserForTenant(), or ensure TenantContextFilter/gRPC interceptor has set context.");
    }
    return tenantId;
  }

  @Override
  public UUID userId() {
    UUID userId = userIdOrNullIfUnauthenticated();
    if (userId == null) {
      throw new IllegalStateException(
          "No user context. Use PrincipalContext.withPrincipal() or withSystemUserForTenant().");
    }
    return userId;
  }

  @Override
  public @Nullable UUID tenantIdOrNullIfUnauthenticated() {
    // 1. Try SecurityContext (primary for HTTP). If authenticated but missing claims, fail closed.
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
      UUID tenantId = PrincipalIdsExtractor.tenantId(auth);
      if (tenantId == null) {
        throw new IllegalStateException(
            "Authenticated but missing tenant_id. JWT must include tenant_id claim; "
                + "DesktopAuthentication must provide tenantId.");
      }
      return tenantId;
    }
    // 2. Fallback to TenantContext (for gRPC/EventBus with explicit set)
    return TenantContext.get();
  }

  @Override
  public @Nullable UUID userIdOrNullIfUnauthenticated() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
      UUID userId = PrincipalIdsExtractor.userId(auth);
      if (userId == null) {
        throw new IllegalStateException(
            "Authenticated but missing user_id. JWT must include user_id claim; "
                + "DesktopAuthentication must provide userId.");
      }
      return userId;
    }
    return null;
  }

  @Override
  public List<String> authorityNamesOrEmptyIfUnauthenticated() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
      return List.of();
    }
    return AuthorityMappings.fromAuthenticationAuthorities(auth.getAuthorities());
  }

  @Override
  public void withPrincipal(UUID tenantId, UUID userId, Runnable action) {
    withPrincipal(
        tenantId,
        userId,
        () -> {
          action.run();
          return null;
        });
  }

  @Override
  public <T> T withPrincipal(UUID tenantId, UUID userId, Supplier<T> action) {
    List<String> authorities =
        userId.equals(UserIds.SYSTEM)
            ? List.of(Authorities.SCOPE_SYSTEM)
            : List.of(Authorities.SCOPE_READ);
    return withPrincipal(tenantId, userId, authorities, action);
  }

  @Override
  public void withPrincipal(
      UUID tenantId, UUID userId, Collection<String> authorities, Runnable action) {
    withPrincipal(
        tenantId,
        userId,
        authorities,
        () -> {
          action.run();
          return null;
        });
  }

  @Override
  public <T> T withPrincipal(
      UUID tenantId, UUID userId, Collection<String> authorities, Supplier<T> action) {
    UUID previousTenant = TenantContext.get();
    SecurityContext previousSecurity = SecurityContextHolder.getContext();
    try {
      TenantContext.set(tenantId);
      setSecurityContext(tenantId, userId, authorities);
      return action.get();
    } finally {
      restoreContext(previousTenant, previousSecurity);
    }
  }

  @Override
  public void withSystemUserForTenant(UUID tenantId, Runnable action) {
    withPrincipal(tenantId, UserIds.SYSTEM, action);
  }

  @Override
  public <T> T withSystemUserForTenant(UUID tenantId, Supplier<T> action) {
    return withPrincipal(tenantId, UserIds.SYSTEM, action);
  }

  @Override
  public void withSystemContext(Runnable action) {
    withPrincipal(TenantIds.SYSTEM, UserIds.SYSTEM, action);
  }

  @Override
  public <T> T withSystemContext(Supplier<T> action) {
    return withPrincipal(TenantIds.SYSTEM, UserIds.SYSTEM, action);
  }

  private void restoreContext(@Nullable UUID previousTenant, SecurityContext previousSecurity) {
    SecurityContextHolder.setContext(previousSecurity);
    if (previousTenant != null) {
      TenantContext.set(previousTenant);
    } else {
      TenantContext.clear();
    }
  }

  private void setSecurityContext(UUID tenantId, UUID userId, Collection<String> authorityNames) {
    List<String> canonicalAuthorities = AuthorityMappings.sanitizeAuthorityNames(authorityNames);
    if (canonicalAuthorities.isEmpty()) {
      throw new IllegalStateException(
          "No canonical authorities available for principal context; refusing to create authentication.");
    }
    List<GrantedAuthority> authorities =
        canonicalAuthorities.stream().<GrantedAuthority>map(SimpleGrantedAuthority::new).toList();
    SecurityContext ctx = SecurityContextHolder.createEmptyContext();
    ctx.setAuthentication(new InternalPrincipalAuthentication(tenantId, userId, authorities));
    SecurityContextHolder.setContext(ctx);
  }
}
