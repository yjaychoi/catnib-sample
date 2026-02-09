package com.catnib.poc.editor.usecase.authz;

import com.catnib.poc.common.authz.AccessDecision;
import com.catnib.poc.common.authz.ResourceAuthorizer;
import com.catnib.poc.common.authz.ResourceRole;
import com.catnib.poc.common.authz.RoleBinding;
import com.catnib.poc.common.authz.RoleBindingQuery;
import com.catnib.poc.common.event.ResourceTypes;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.authz.ResourceAccessInfo;
import com.catnib.poc.editor.dto.authz.ResourceAccessQuery;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
  private final EditorRoleBindingStore roleBindingStore;
  private final ResourceAuthorizer resourceAuthorizer;

  public CheckResourceAccess(
      ProjectRepository projectRepository,
      EditorRoleBindingStore roleBindingStore,
      ResourceAuthorizer resourceAuthorizer) {
    this.projectRepository = projectRepository;
    this.roleBindingStore = roleBindingStore;
    this.resourceAuthorizer = resourceAuthorizer;
  }

  public ResourceAccessInfo execute(ResourceAccessQuery query) {
    AccessDecision decision =
        switch (query.resourceType()) {
          case ResourceTypes.PROJECT -> checkProjectAccess(query);
          case ResourceTypes.DOCUMENT ->
              AccessDecision.deny("Document authorization not yet implemented");
          default -> AccessDecision.deny("Unknown resource type: " + query.resourceType());
        };
    return decision.allowed()
        ? ResourceAccessInfo.allowed()
        : ResourceAccessInfo.denied(decision.reason());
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

    @Nullable ResourceRole roleBinding = resolveRoleBinding(project, userId);
    @Nullable Authentication authentication =
        SecurityContextHolder.getContext().getAuthentication();
    return resourceAuthorizer.decide(
        authentication, userId, query.action(), project.getCreatedByUserId(), roleBinding);
  }

  private @Nullable ResourceRole resolveRoleBinding(Project project, UUID userId) {
    return roleBindingStore
        .find(
            new RoleBindingQuery(
                project.getTenantId(), ResourceTypes.PROJECT, project.getId(), userId))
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
