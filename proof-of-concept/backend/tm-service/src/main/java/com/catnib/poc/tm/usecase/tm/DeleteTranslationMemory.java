package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.common.authz.ResourceAction;
import com.catnib.poc.common.authz.ResourceType;
import com.catnib.poc.common.event.TransactionalEventPublisher;
import com.catnib.poc.common.exception.ResourceNotFoundException;
import com.catnib.poc.contracts.events.ResourcePermissionsChangedEvent;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import com.catnib.poc.tm.usecase.authz.TmRoleBindingStore;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Use case for deleting a translation memory and its translation units. */
@Service
@Transactional
public class DeleteTranslationMemory {

  private final TranslationMemoryRepository repository;
  private final CheckResourceAccess checkResourceAccess;
  private final TmRoleBindingStore roleBindingStore;
  private final TransactionalEventPublisher transactionalEventPublisher;

  public DeleteTranslationMemory(
      TranslationMemoryRepository repository,
      CheckResourceAccess checkResourceAccess,
      TmRoleBindingStore roleBindingStore,
      TransactionalEventPublisher transactionalEventPublisher) {
    this.repository = repository;
    this.checkResourceAccess = checkResourceAccess;
    this.roleBindingStore = roleBindingStore;
    this.transactionalEventPublisher = transactionalEventPublisher;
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

    checkResourceAccess.requireTranslationMemoryWriteAccess(tm, ResourceAction.DELETE);

    // 2. Delete role bindings and TM in the same transaction.
    roleBindingStore.deleteByResource(tm.getTenantId(), ResourceType.TRANSLATION_MEMORY, tmId);
    repository.delete(tm);

    // 3. Publish cache invalidation event after commit.
    transactionalEventPublisher.publishAfterCommit(
        ResourcePermissionsChangedEvent.newBuilder()
            .setTenantId(tm.getTenantId().toString())
            .setResourceType(ResourceType.TRANSLATION_MEMORY.wireValue())
            .setResourceId(tmId.toString())
            .addAllAffectedUserIds(List.of()) // Empty list implies ALL users in tenant
            .setResourceTypeEnum(ResourceType.TRANSLATION_MEMORY.toProto())
            .setReason("Resource deleted")
            .build());
  }
}
