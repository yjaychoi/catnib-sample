package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.common.authz.ResourceRole;
import com.catnib.poc.common.authz.RoleBindingMutation;
import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.ResourceTypes;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.contracts.events.ResourcePermissionsChangedEvent;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tm.CreateTranslationMemoryCommand;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.authz.TmRoleBindingStore;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Use case for creating a new translation memory. */
@Service
@Transactional
public class CreateTranslationMemory {

  private final TranslationMemoryRepository repository;
  private final TmRoleBindingStore roleBindingStore;
  private final EventBus eventBus;
  private final PrincipalContext principalContext;

  public CreateTranslationMemory(
      TranslationMemoryRepository repository,
      TmRoleBindingStore roleBindingStore,
      EventBus eventBus,
      PrincipalContext principalContext) {
    this.repository = repository;
    this.roleBindingStore = roleBindingStore;
    this.eventBus = eventBus;
    this.principalContext = principalContext;
  }

  public TranslationMemorySummary execute(CreateTranslationMemoryCommand command) {
    UUID tenantId = principalContext.tenantId();
    UUID userId = principalContext.userId();
    TranslationMemory tm =
        repository.save(
            new TranslationMemory(
                command.name(), command.canonicalSourceLang(), command.canonicalTargetLangs()));
    roleBindingStore.upsert(
        new RoleBindingMutation(
            tenantId, ResourceTypes.TRANSLATION_MEMORY, tm.getId(), userId, ResourceRole.OWNER));
    publishAfterCommit(
        ResourcePermissionsChangedEvent.newBuilder()
            .setTenantId(tenantId.toString())
            .setResourceType(ResourceTypes.TRANSLATION_MEMORY)
            .setResourceId(tm.getId().toString())
            .addAllAffectedUserIds(List.of(userId.toString()))
            .setReason("Role bindings changed")
            .build());
    return TranslationMemorySummary.from(tm);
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
