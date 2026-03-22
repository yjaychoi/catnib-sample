package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.common.authz.ResourceRole;
import com.catnib.poc.common.authz.ResourceType;
import com.catnib.poc.common.authz.RoleBindingMutation;
import com.catnib.poc.common.event.TransactionalEventPublisher;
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

/** Use case for creating a new translation memory. */
@Service
@Transactional
public class CreateTranslationMemory {

  private final TranslationMemoryRepository repository;
  private final TmRoleBindingStore roleBindingStore;
  private final TransactionalEventPublisher transactionalEventPublisher;
  private final PrincipalContext principalContext;

  public CreateTranslationMemory(
      TranslationMemoryRepository repository,
      TmRoleBindingStore roleBindingStore,
      TransactionalEventPublisher transactionalEventPublisher,
      PrincipalContext principalContext) {
    this.repository = repository;
    this.roleBindingStore = roleBindingStore;
    this.transactionalEventPublisher = transactionalEventPublisher;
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
            tenantId, ResourceType.TRANSLATION_MEMORY, tm.getId(), userId, ResourceRole.OWNER));
    transactionalEventPublisher.publishAfterCommit(
        ResourcePermissionsChangedEvent.newBuilder()
            .setTenantId(tenantId.toString())
            .setResourceType(ResourceType.TRANSLATION_MEMORY.wireValue())
            .setResourceId(tm.getId().toString())
            .addAllAffectedUserIds(List.of(userId.toString()))
            .setResourceTypeEnum(ResourceType.TRANSLATION_MEMORY.toProto())
            .setReason("Role bindings changed")
            .build());
    return TranslationMemorySummary.from(tm);
  }
}
