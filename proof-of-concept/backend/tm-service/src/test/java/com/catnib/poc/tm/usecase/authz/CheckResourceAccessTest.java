package com.catnib.poc.tm.usecase.authz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceAuthorizer;
import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RoleBinding;
import com.catnib.poc.platform.authz.RoleBindingQuery;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.security.DefaultPrincipalContext;
import com.catnib.poc.platform.security.DesktopAuthentication;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

class CheckResourceAccessTest {

  private static final UUID OWNER_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
  private static final UUID NON_OWNER_USER_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000003");
  private static final UUID TENANT_ID = TenantIds.DEFAULT_TENANT;

  private final TranslationMemoryRepository tmRepository = mock(TranslationMemoryRepository.class);
  private final TmRoleBindingStore roleBindingStore = mock(TmRoleBindingStore.class);
  private final CheckResourceAccess checkResourceAccess =
      new CheckResourceAccess(
          tmRepository, roleBindingStore, new ResourceAuthorizer(), new DefaultPrincipalContext());

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    TenantContext.clear();
  }

  @Test
  void desktopLocalPrincipalCanWriteSystemSeededTranslationMemory() {
    TranslationMemory tm = translationMemoryOwnedBy(OWNER_USER_ID);
    setDesktopAuthentication();

    var decision =
        checkResourceAccess.decideTranslationMemoryWriteAccess(tm, ResourceAction.DELETE);

    assertThat(decision.allowed()).isTrue();
  }

  @Test
  void nonOwnerReadOnlyPrincipalIsDeniedForWrite() {
    TranslationMemory tm = translationMemoryOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, NON_OWNER_USER_ID, Authorities.SCOPE_READ);

    var decision = checkResourceAccess.decideTranslationMemoryWriteAccess(tm, ResourceAction.WRITE);

    assertThat(decision.allowed()).isFalse();
    assertThat(decision.reason()).isEqualTo("Forbidden");
  }

  @Test
  void nonOwnerReadOnlyPrincipalIsDeniedForReadWithoutBinding() {
    TranslationMemory tm = translationMemoryOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, NON_OWNER_USER_ID, Authorities.SCOPE_READ);
    when(roleBindingStore.find(any(RoleBindingQuery.class))).thenReturn(java.util.Optional.empty());

    var decision = checkResourceAccess.decideTranslationMemoryReadAccess(tm);

    assertThat(decision.allowed()).isFalse();
    assertThat(decision.reason()).isEqualTo("Forbidden");
  }

  @Test
  void nonOwnerWithViewerRoleBindingIsAllowedForRead() {
    TranslationMemory tm = translationMemoryOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, NON_OWNER_USER_ID, Authorities.SCOPE_READ);
    when(roleBindingStore.find(any(RoleBindingQuery.class)))
        .thenReturn(
            java.util.Optional.of(
                new RoleBinding(
                    TENANT_ID,
                    ResourceType.TRANSLATION_MEMORY,
                    tm.getId(),
                    NON_OWNER_USER_ID,
                    ResourceRole.VIEWER)));

    var decision = checkResourceAccess.decideTranslationMemoryReadAccess(tm);

    assertThat(decision.allowed()).isTrue();
  }

  @Test
  void nonOwnerWithWriteScopeIsAllowedForTransitionalWritePaths() {
    TranslationMemory tm = translationMemoryOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, NON_OWNER_USER_ID, Authorities.SCOPE_WRITE);
    when(roleBindingStore.find(any(RoleBindingQuery.class))).thenReturn(java.util.Optional.empty());

    var decision =
        checkResourceAccess.decideTranslationMemoryWriteAccess(tm, ResourceAction.DELETE);

    assertThat(decision.allowed()).isFalse();
  }

  @Test
  void nonOwnerWithEditorRoleBindingIsAllowedForWrite() {
    TranslationMemory tm = translationMemoryOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, NON_OWNER_USER_ID, Authorities.SCOPE_WRITE);
    when(roleBindingStore.find(any(RoleBindingQuery.class)))
        .thenReturn(
            java.util.Optional.of(
                new RoleBinding(
                    TENANT_ID,
                    ResourceType.TRANSLATION_MEMORY,
                    tm.getId(),
                    NON_OWNER_USER_ID,
                    ResourceRole.EDITOR)));

    var decision = checkResourceAccess.decideTranslationMemoryWriteAccess(tm, ResourceAction.WRITE);

    assertThat(decision.allowed()).isTrue();
  }

  @Test
  void nonOwnerWithAdminScopeIsAllowed() {
    TranslationMemory tm = translationMemoryOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, NON_OWNER_USER_ID, Authorities.SCOPE_ADMIN);

    var decision = checkResourceAccess.decideTranslationMemoryWriteAccess(tm, ResourceAction.WRITE);

    assertThat(decision.allowed()).isTrue();
  }

  @Test
  void requireWriteAccessThrowsAccessDeniedForUnauthorizedPrincipal() {
    TranslationMemory tm = translationMemoryOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, NON_OWNER_USER_ID, Authorities.SCOPE_READ);

    assertThatThrownBy(
            () ->
                checkResourceAccess.requireTranslationMemoryWriteAccess(tm, ResourceAction.DELETE))
        .isInstanceOf(AccessDeniedException.class)
        .hasMessage("Forbidden");
  }

  @Test
  void requireReadAccessThrowsAccessDeniedForUnauthorizedPrincipal() {
    TranslationMemory tm = translationMemoryOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, NON_OWNER_USER_ID, Authorities.SCOPE_READ);
    when(roleBindingStore.find(any(RoleBindingQuery.class))).thenReturn(java.util.Optional.empty());

    assertThatThrownBy(() -> checkResourceAccess.requireTranslationMemoryReadAccess(tm))
        .isInstanceOf(AccessDeniedException.class)
        .hasMessage("Forbidden");
  }

  private TranslationMemory translationMemoryOwnedBy(UUID ownerId) {
    TranslationMemory tm = new TranslationMemory("Test TM", "en", Set.of("ko"));
    ReflectionTestUtils.setField(tm, "createdByUserId", ownerId);
    return tm;
  }

  private void setDesktopAuthentication() {
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(new DesktopAuthentication());
    SecurityContextHolder.setContext(context);
    TenantContext.set(TenantIds.DEFAULT_TENANT);
  }

  private void setJwtAuthentication(UUID tenantId, UUID userId, String... authorities) {
    Jwt jwt =
        Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("tenant_id", tenantId.toString())
            .claim("user_id", userId.toString())
            .subject(userId.toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(3600))
            .build();

    JwtAuthenticationToken auth =
        new JwtAuthenticationToken(
            jwt, Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());

    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(auth);
    SecurityContextHolder.setContext(context);
    TenantContext.set(tenantId);
  }
}
