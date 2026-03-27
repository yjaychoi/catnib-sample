package com.catnib.poc.editor.usecase.authz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.platform.Authorities;
import com.catnib.poc.platform.TenantIds;
import com.catnib.poc.platform.authz.ResourceAuthorizer;
import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RoleBinding;
import com.catnib.poc.platform.authz.RoleBindingQuery;
import com.catnib.poc.platform.rls.TenantContext;
import com.catnib.poc.platform.security.DefaultPrincipalContext;
import java.time.Instant;
import java.util.Arrays;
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

  private final ProjectRepository projectRepository = mock(ProjectRepository.class);
  private final DocumentRepository documentRepository = mock(DocumentRepository.class);
  private final EditorRoleBindingStore roleBindingStore = mock(EditorRoleBindingStore.class);
  private final CheckResourceAccess checkResourceAccess =
      new CheckResourceAccess(
          projectRepository,
          documentRepository,
          roleBindingStore,
          new ResourceAuthorizer(),
          new DefaultPrincipalContext());

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    TenantContext.clear();
  }

  @Test
  void ownerIsAllowedToReadProject() {
    Project project = projectOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, OWNER_USER_ID, Authorities.SCOPE_READ);

    assertThat(checkResourceAccess.currentUserIdOrThrow()).isEqualTo(OWNER_USER_ID);
    assertThat(checkResourceAccess.currentPrincipalHasGlobalBypass()).isFalse();
    checkResourceAccess.requireProjectReadAccess(project);
  }

  @Test
  void nonOwnerWithoutBindingIsDeniedForRead() {
    Project project = projectOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, NON_OWNER_USER_ID, Authorities.SCOPE_READ);
    when(roleBindingStore.find(any(RoleBindingQuery.class))).thenReturn(java.util.Optional.empty());

    assertThatThrownBy(() -> checkResourceAccess.requireProjectReadAccess(project))
        .isInstanceOf(AccessDeniedException.class)
        .hasMessage("Forbidden");
  }

  @Test
  void nonOwnerWithViewerBindingIsAllowedForRead() {
    Project project = projectOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, NON_OWNER_USER_ID, Authorities.SCOPE_READ);
    when(roleBindingStore.find(any(RoleBindingQuery.class)))
        .thenReturn(
            java.util.Optional.of(
                new RoleBinding(
                    TENANT_ID,
                    ResourceType.PROJECT,
                    project.getId(),
                    NON_OWNER_USER_ID,
                    ResourceRole.VIEWER)));

    checkResourceAccess.requireProjectReadAccess(project);
  }

  @Test
  void adminScopeBypassesProjectReadBindingRequirements() {
    Project project = projectOwnedBy(OWNER_USER_ID);
    setJwtAuthentication(TENANT_ID, NON_OWNER_USER_ID, Authorities.SCOPE_ADMIN);

    assertThat(checkResourceAccess.currentPrincipalHasGlobalBypass()).isTrue();
    checkResourceAccess.requireProjectReadAccess(project);
  }

  private Project projectOwnedBy(UUID ownerId) {
    Project project = new Project("Test Project");
    ReflectionTestUtils.setField(project, "createdByUserId", ownerId);
    return project;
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
