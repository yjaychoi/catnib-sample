package com.catnib.poc.editor.usecase.project;

import com.catnib.poc.common.authz.ResourceRole;
import com.catnib.poc.common.authz.RoleBindingMutation;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.ResourceTypes;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.contracts.events.ResourcePermissionsChangedEvent;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.project.CreateProjectCommand;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.authz.EditorRoleBindingStore;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Use case for creating a new project. */
@Service
@Transactional
public class CreateProject {

  private final ProjectRepository repository;
  private final EditorRoleBindingStore roleBindingStore;
  private final EventBus eventBus;
  private final PrincipalContext principalContext;

  public CreateProject(
      ProjectRepository repository,
      EditorRoleBindingStore roleBindingStore,
      EventBus eventBus,
      PrincipalContext principalContext) {
    this.repository = repository;
    this.roleBindingStore = roleBindingStore;
    this.eventBus = eventBus;
    this.principalContext = principalContext;
  }

  public ProjectSummary execute(CreateProjectCommand command) {
    UUID tenantId = principalContext.tenantId();
    UUID userId = principalContext.userId();
    Project project = repository.save(CreateProjectCommand.from(command));
    roleBindingStore.upsert(
        new RoleBindingMutation(
            tenantId, ResourceTypes.PROJECT, project.getId(), userId, ResourceRole.OWNER));
    publishAfterCommit(
        ResourcePermissionsChangedEvent.newBuilder()
            .setTenantId(tenantId.toString())
            .setResourceType(ResourceTypes.PROJECT)
            .setResourceId(project.getId().toString())
            .addAllAffectedUserIds(List.of(userId.toString()))
            .setReason("Role bindings changed")
            .build());
    return ProjectSummary.from(project);
  }

  private void publishAfterCommit(ResourcePermissionsChangedEvent event) {
    if (TransactionSynchronizationManager.isSynchronizationActive()
        && TransactionSynchronizationManager.isActualTransactionActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              eventBus.publish(event);
            }
          });
      return;
    }
    eventBus.publish(event);
  }
}
