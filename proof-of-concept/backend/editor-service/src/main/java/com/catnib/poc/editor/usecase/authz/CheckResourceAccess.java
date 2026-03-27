package com.catnib.poc.editor.usecase.authz;

import com.catnib.poc.editor.domain.document.Document;
import com.catnib.poc.editor.domain.document.DocumentRepository;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.authz.ResourceAccessInfo;
import com.catnib.poc.editor.dto.authz.ResourceAccessQuery;
import com.catnib.poc.platform.authz.AccessDecision;
import com.catnib.poc.platform.authz.AuthorityBypassPolicy;
import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceAuthorizer;
import com.catnib.poc.platform.authz.ResourceRole;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.authz.RoleBinding;
import com.catnib.poc.platform.authz.RoleBindingQuery;
import com.catnib.poc.platform.security.PrincipalContext;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Authorization use case for editor-owned resources.
 *
 * <p>Tenant context is established by gRPC server interceptors.
 */
@Service
public class CheckResourceAccess {

  private static final Logger log = LoggerFactory.getLogger(CheckResourceAccess.class);

  private final ProjectRepository projectRepository;
  private final DocumentRepository documentRepository;
  private final EditorRoleBindingStore roleBindingStore;
  private final ResourceAuthorizer resourceAuthorizer;
  private final PrincipalContext principalContext;

  public CheckResourceAccess(
      ProjectRepository projectRepository,
      DocumentRepository documentRepository,
      EditorRoleBindingStore roleBindingStore,
      ResourceAuthorizer resourceAuthorizer,
      PrincipalContext principalContext) {
    this.projectRepository = projectRepository;
    this.documentRepository = documentRepository;
    this.roleBindingStore = roleBindingStore;
    this.resourceAuthorizer = resourceAuthorizer;
    this.principalContext = principalContext;
  }

  public ResourceAccessInfo execute(ResourceAccessQuery query) {
    AccessDecision decision =
        switch (query.resourceType()) {
          case PROJECT -> checkProjectAccess(query);
          case DOCUMENT -> checkDocumentAccess(query);
          case TRANSLATION_MEMORY ->
              AccessDecision.deny("Editor service does not own this resource");
        };
    return decision.allowed()
        ? ResourceAccessInfo.allowed()
        : ResourceAccessInfo.denied(decision.reason());
  }

  /** Enforces final read authorization for a project. */
  public void requireProjectReadAccess(Project project) {
    requireProjectAccess(project, ResourceAction.READ);
  }

  /** Enforces final authorization for a project/action pair. */
  public void requireProjectAccess(Project project, ResourceAction action) {
    AccessDecision decision = decideProjectAccess(project, action);
    if (!decision.allowed()) {
      throw new AccessDeniedException(decision.reason());
    }
  }

  /** Returns true when the current principal can bypass project-level resource filtering. */
  public boolean currentPrincipalHasGlobalBypass() {
    return AuthorityBypassPolicy.hasGlobalBypass(
        SecurityContextHolder.getContext().getAuthentication());
  }

  /** Returns the current user for authorization-aware filtering, or throws when unauthenticated. */
  public UUID currentUserIdOrThrow() {
    @Nullable UUID userId = principalContext.userIdOrNullIfUnauthenticated();
    if (userId == null) {
      throw new AccessDeniedException("Unauthenticated");
    }
    return userId;
  }

  private AccessDecision checkProjectAccess(ResourceAccessQuery query) {
    if (query.action() == null) {
      return AccessDecision.deny("Missing resource action");
    }

    @Nullable UUID userId = parseUuid(query.userId(), "user");
    if (userId == null) {
      return AccessDecision.deny("Invalid user ID format");
    }

    @Nullable UUID projectId = parseUuid(query.resourceId(), "resource");
    if (projectId == null) {
      return AccessDecision.deny("Invalid resource ID format");
    }

    @Nullable Project project = projectRepository.findById(projectId).orElse(null);
    if (project == null) {
      return AccessDecision.deny("Resource not found or access denied");
    }

    return decideProjectAccess(project, userId, query.action());
  }

  private AccessDecision decideProjectAccess(Project project, ResourceAction action) {
    @Nullable UUID userId = principalContext.userIdOrNullIfUnauthenticated();
    if (userId == null) {
      return AccessDecision.deny("Unauthenticated");
    }
    return decideProjectAccess(project, userId, action);
  }

  private AccessDecision decideProjectAccess(Project project, UUID userId, ResourceAction action) {
    @Nullable ResourceRole roleBinding = resolveRoleBinding(project, userId);
    @Nullable Authentication authentication =
        SecurityContextHolder.getContext().getAuthentication();
    return resourceAuthorizer.decide(
        authentication, userId, action, project.getCreatedByUserId(), roleBinding);
  }

  private @Nullable ResourceRole resolveRoleBinding(Project project, UUID userId) {
    return roleBindingStore
        .find(
            new RoleBindingQuery(
                project.getTenantId(), ResourceType.PROJECT, project.getId(), userId))
        .map(RoleBinding::role)
        .orElse(null);
  }

  private AccessDecision checkDocumentAccess(ResourceAccessQuery query) {
    if (query.action() == null) {
      return AccessDecision.deny("Missing resource action");
    }

    @Nullable UUID userId = parseUuid(query.userId(), "user");
    if (userId == null) {
      return AccessDecision.deny("Invalid user ID format");
    }

    @Nullable UUID documentId = parseUuid(query.resourceId(), "resource");
    if (documentId == null) {
      return AccessDecision.deny("Invalid resource ID format");
    }

    @Nullable Document document = documentRepository.findById(documentId).orElse(null);
    if (document == null) {
      return AccessDecision.deny("Resource not found or access denied");
    }

    return decideDocumentAccess(document, userId, query.action());
  }

  private AccessDecision decideDocumentAccess(
      Document document, UUID userId, ResourceAction action) {
    @Nullable Authentication authentication =
        SecurityContextHolder.getContext().getAuthentication();
    @Nullable ResourceRole roleBinding = resolveRoleBinding(document, userId);
    return resourceAuthorizer.decide(
        authentication, userId, action, document.getCreatedByUserId(), roleBinding);
  }

  private @Nullable ResourceRole resolveRoleBinding(Document document, UUID userId) {
    return roleBindingStore
        .find(
            new RoleBindingQuery(
                document.getTenantId(), ResourceType.DOCUMENT, document.getId(), userId))
        .map(RoleBinding::role)
        .orElse(null);
  }

  private @Nullable UUID parseUuid(String value, String fieldLabel) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      log.warn("Invalid {} UUID in authorization request: {}", fieldLabel, e.getMessage());
      return null;
    }
  }
}
