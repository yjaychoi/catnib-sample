package com.catnib.poc.platform.security;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.rls.TenantContext;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

class PrincipalContextTest {

  private final DefaultPrincipalContext principalContext = new DefaultPrincipalContext();

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    TenantContext.clear();
  }

  @Test
  void tenantIdThrowsWhenNoContext() {
    assertThatThrownBy(principalContext::tenantId).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void withPrincipalSetsAndRestoresContext() {
    UUID tenantId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();

    principalContext.withPrincipal(
        tenantId,
        userId,
        () -> {
          assertThat(TenantContext.get()).isEqualTo(tenantId);
          Authentication auth =
              requireNonNull(
                  SecurityContextHolder.getContext().getAuthentication(), "expected auth");
          assertThat(auth).isInstanceOf(InternalPrincipalAuthentication.class);
          InternalPrincipalAuthentication internal = (InternalPrincipalAuthentication) auth;
          assertThat(internal.getTenantId()).isEqualTo(tenantId);
          assertThat(internal.getUserId()).isEqualTo(userId);
          assertThat(principalContext.authorityNamesOrEmptyIfUnauthenticated())
              .containsExactly(Authorities.SCOPE_READ);
        });

    assertThat(TenantContext.get()).isNull();
    assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
  }

  @Test
  void nestedWithPrincipalRestoresOuterContext() {
    UUID tenantA = UUID.randomUUID();
    UUID userA = UUID.randomUUID();
    UUID tenantB = UUID.randomUUID();
    UUID userB = UUID.randomUUID();

    principalContext.withPrincipal(
        tenantA,
        userA,
        () -> {
          principalContext.withPrincipal(
              tenantB,
              userB,
              () -> {
                assertThat(TenantContext.get()).isEqualTo(tenantB);
              });
          assertThat(TenantContext.get()).isEqualTo(tenantA);
        });
  }

  @Test
  void withSystemUserForTenantUsesSystemUser() {
    principalContext.withSystemUserForTenant(
        TenantIds.DEFAULT_TENANT,
        () -> {
          Authentication auth =
              requireNonNull(
                  SecurityContextHolder.getContext().getAuthentication(), "expected auth");
          InternalPrincipalAuthentication internal = (InternalPrincipalAuthentication) auth;
          assertThat(internal.getTenantId()).isEqualTo(TenantIds.DEFAULT_TENANT);
          assertThat(internal.getUserId()).isEqualTo(UserIds.SYSTEM);
        });
  }

  @Test
  void withSystemContextUsesSystemTenantAndUser() {
    principalContext.withSystemContext(
        () -> {
          Authentication auth =
              requireNonNull(
                  SecurityContextHolder.getContext().getAuthentication(), "expected auth");
          InternalPrincipalAuthentication internal = (InternalPrincipalAuthentication) auth;
          assertThat(internal.getTenantId()).isEqualTo(TenantIds.SYSTEM);
          assertThat(internal.getUserId()).isEqualTo(UserIds.SYSTEM);
          assertThat(principalContext.authorityNamesOrEmptyIfUnauthenticated())
              .containsExactly(Authorities.SCOPE_SYSTEM);
        });
  }

  @Test
  void withPrincipalOverloadUsesExplicitAuthorities() {
    UUID tenantId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    principalContext.withPrincipal(
        tenantId,
        userId,
        List.of(Authorities.SCOPE_ADMIN, Authorities.SCOPE_READ),
        () -> {
          assertThat(principalContext.authorityNamesOrEmptyIfUnauthenticated())
              .containsExactly(Authorities.SCOPE_ADMIN, Authorities.SCOPE_READ);
        });
  }
}
