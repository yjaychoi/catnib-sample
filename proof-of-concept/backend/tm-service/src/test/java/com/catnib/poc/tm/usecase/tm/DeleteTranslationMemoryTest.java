package com.catnib.poc.tm.usecase.tm;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.catnib.poc.platform.authz.ResourceAction;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.event.TransactionalEventPublisher;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import com.catnib.poc.tm.usecase.authz.TmRoleBindingStore;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.security.access.AccessDeniedException;

class DeleteTranslationMemoryTest {

  private final TranslationMemoryRepository repository = mock(TranslationMemoryRepository.class);
  private final CheckResourceAccess checkResourceAccess = mock(CheckResourceAccess.class);
  private final TmRoleBindingStore roleBindingStore = mock(TmRoleBindingStore.class);
  private final TransactionalEventPublisher transactionalEventPublisher =
      mock(TransactionalEventPublisher.class);
  private final DeleteTranslationMemory useCase =
      new DeleteTranslationMemory(
          repository, checkResourceAccess, roleBindingStore, transactionalEventPublisher);

  @Test
  void requiresDeleteAuthorizationBeforeMutationAndEventPublication() {
    UUID tmId = UUID.randomUUID();
    UUID tenantId = UUID.randomUUID();
    TranslationMemory tm = mock(TranslationMemory.class);
    when(tm.getTenantId()).thenReturn(tenantId);
    when(repository.findById(tmId)).thenReturn(Optional.of(tm));

    useCase.execute(tmId);

    InOrder inOrder =
        inOrder(repository, checkResourceAccess, roleBindingStore, transactionalEventPublisher);
    inOrder.verify(repository).findById(tmId);
    inOrder
        .verify(checkResourceAccess)
        .requireTranslationMemoryWriteAccess(tm, ResourceAction.DELETE);
    inOrder
        .verify(roleBindingStore)
        .deleteByResource(tenantId, ResourceType.TRANSLATION_MEMORY, tmId);
    inOrder.verify(repository).delete(tm);
    inOrder
        .verify(transactionalEventPublisher)
        .publishAfterCommit(org.mockito.ArgumentMatchers.any());
  }

  @Test
  void deniedDeleteDoesNotMutateOrPublishInvalidation() {
    UUID tmId = UUID.randomUUID();
    TranslationMemory tm = mock(TranslationMemory.class);
    when(repository.findById(tmId)).thenReturn(Optional.of(tm));
    doThrow(new AccessDeniedException("Forbidden"))
        .when(checkResourceAccess)
        .requireTranslationMemoryWriteAccess(tm, ResourceAction.DELETE);

    assertThatThrownBy(() -> useCase.execute(tmId)).isInstanceOf(AccessDeniedException.class);

    verifyNoInteractions(roleBindingStore, transactionalEventPublisher);
  }

  @Test
  void missingTranslationMemoryFailsBeforeAuthorization() {
    UUID tmId = UUID.randomUUID();
    when(repository.findById(tmId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> useCase.execute(tmId))
        .isInstanceOf(ResourceNotFoundException.class)
        .hasMessageContaining("TranslationMemory");

    verifyNoInteractions(checkResourceAccess, roleBindingStore, transactionalEventPublisher);
  }
}
