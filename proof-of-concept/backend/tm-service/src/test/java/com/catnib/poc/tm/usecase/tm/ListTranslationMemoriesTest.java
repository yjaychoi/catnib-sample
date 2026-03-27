package com.catnib.poc.tm.usecase.tm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tm.ListTranslationMemoriesQuery;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;

class ListTranslationMemoriesTest {

  private final TranslationMemoryRepository repository = mock(TranslationMemoryRepository.class);
  private final CheckResourceAccess checkResourceAccess = mock(CheckResourceAccess.class);
  private final ListTranslationMemories useCase =
      new ListTranslationMemories(repository, checkResourceAccess);

  @Test
  void batchLoadsTargetLanguagesOncePerExecution() {
    UUID tmId = UUID.randomUUID();
    TranslationMemory tm = new TranslationMemory("List TM", "en-US", Set.of("ko-KR"));
    setIdAndAudit(tm, tmId);

    when(checkResourceAccess.currentPrincipalHasGlobalBypass()).thenReturn(true);
    when(repository.findAll(
            org.mockito.ArgumentMatchers.<Specification<TranslationMemory>>any(),
            org.mockito.ArgumentMatchers.any(org.springframework.data.domain.Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(tm), PageRequest.of(0, 50), 1));
    when(repository.findTargetLangsByTmIds(List.of(tmId)))
        .thenReturn(Map.of(tmId, Set.of("ja-JP", "ko-KR")));

    PageOf<TranslationMemorySummary> page =
        useCase.execute(new ListTranslationMemoriesQuery(0, 50, null, null, null));

    assertThat(page.items())
        .singleElement()
        .satisfies(summary -> assertThat(summary.targetLangs()).containsExactly("ja-JP", "ko-KR"));
    verify(repository).findTargetLangsByTmIds(List.of(tmId));
    verify(checkResourceAccess).currentPrincipalHasGlobalBypass();
  }

  @Test
  void skipsBatchLookupWhenPageIsEmpty() {
    when(checkResourceAccess.currentPrincipalHasGlobalBypass()).thenReturn(true);
    when(repository.findAll(
            org.mockito.ArgumentMatchers.<Specification<TranslationMemory>>any(),
            org.mockito.ArgumentMatchers.any(org.springframework.data.domain.Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));

    PageOf<TranslationMemorySummary> page =
        useCase.execute(new ListTranslationMemoriesQuery(0, 50, null, null, null));

    assertThat(page.items()).isEmpty();
    verify(repository, never()).findTargetLangsByTmIds(org.mockito.ArgumentMatchers.anyList());
  }

  private void setIdAndAudit(TranslationMemory tm, UUID id) {
    try {
      java.lang.reflect.Field idField = TranslationMemory.class.getDeclaredField("id");
      idField.setAccessible(true);
      idField.set(tm, id);
      java.lang.reflect.Field createdAtField =
          com.catnib.poc.platform.jpa.BaseEntity.class.getDeclaredField("createdAt");
      createdAtField.setAccessible(true);
      createdAtField.set(tm, Instant.parse("2026-03-25T00:00:00Z"));
      java.lang.reflect.Field updatedAtField =
          com.catnib.poc.platform.jpa.BaseEntity.class.getDeclaredField("updatedAt");
      updatedAtField.setAccessible(true);
      updatedAtField.set(tm, Instant.parse("2026-03-25T00:00:01Z"));
      UUID userId = UUID.randomUUID();
      java.lang.reflect.Field createdByField =
          com.catnib.poc.platform.jpa.BaseEntity.class.getDeclaredField("createdByUserId");
      createdByField.setAccessible(true);
      createdByField.set(tm, userId);
      java.lang.reflect.Field updatedByField =
          com.catnib.poc.platform.jpa.BaseEntity.class.getDeclaredField("updatedByUserId");
      updatedByField.setAccessible(true);
      updatedByField.set(tm, userId);
    } catch (ReflectiveOperationException e) {
      throw new LinkageError(e.getMessage(), e);
    }
  }
}
