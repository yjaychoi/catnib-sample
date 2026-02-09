package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.common.event.EventBus;
import com.catnib.poc.common.event.ResourceTypes;
import com.catnib.poc.common.exception.ResourceNotFoundException;
import com.catnib.poc.contracts.events.ResourcePermissionsChangedEvent;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.usecase.authz.TmRoleBindingStore;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Use case for deleting a translation memory and its translation units. */
@Service
@Transactional
public class DeleteTranslationMemory {

  private final TranslationMemoryRepository repository;
  private final TmRoleBindingStore roleBindingStore;
  private final EventBus eventBus;

  public DeleteTranslationMemory(
      TranslationMemoryRepository repository,
      TmRoleBindingStore roleBindingStore,
      EventBus eventBus) {
    this.repository = repository;
    this.roleBindingStore = roleBindingStore;
    this.eventBus = eventBus;
  }

  /**
   * Deletes the translation memory with the given ID.
   *
   * @param tmId the ID of the translation memory to delete
   * @throws ResourceNotFoundException if the translation memory is not found
   */
  public void execute(UUID tmId) {
    // 1. Fetch the TM to verify existence and get Tenant ID (for event)
    TranslationMemory tm =
        repository
            .findById(tmId)
            .orElseThrow(() -> new ResourceNotFoundException("TranslationMemory", tmId));

    // 2. Delete role bindings and TM in the same transaction.
    roleBindingStore.deleteByResource(tm.getTenantId(), ResourceTypes.TRANSLATION_MEMORY, tmId);
    repository.delete(tm);

    // 3. Publish cache invalidation event after commit.
    publishAfterCommit(
        ResourcePermissionsChangedEvent.newBuilder()
            .setTenantId(tm.getTenantId().toString())
            .setResourceType(ResourceTypes.TRANSLATION_MEMORY)
            .setResourceId(tmId.toString())
            .addAllAffectedUserIds(List.of()) // Empty list implies ALL users in tenant
            .setReason("Resource deleted")
            .build());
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
