package com.catnib.poc.tm.usecase.tu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.pagination.MatchedIndices;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitMatchCriteria;
import com.catnib.poc.tm.dto.tu.SearchMatchIndicesQuery;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SearchMatchingTranslationUnitIndicesTest {

  private final TranslationMemoryRepository tmRepository = mock(TranslationMemoryRepository.class);
  private final TranslationUnitRepository tuRepository = mock(TranslationUnitRepository.class);
  private final CheckResourceAccess checkResourceAccess = mock(CheckResourceAccess.class);
  private final SearchMatchingTranslationUnitIndices useCase =
      new SearchMatchingTranslationUnitIndices(tmRepository, tuRepository, checkResourceAccess);

  @Test
  void missingTranslationMemoryFailsWithNotFound() {
    UUID tmId = UUID.randomUUID();
    SearchMatchIndicesQuery query =
        new SearchMatchIndicesQuery("hello", null, null, null, null, null, null, null);
    when(tmRepository.findById(tmId)).thenReturn(java.util.Optional.empty());

    assertThatThrownBy(() -> useCase.execute(tmId, query))
        .isInstanceOf(ResourceNotFoundException.class)
        .hasMessageContaining("TranslationMemory");

    verify(tmRepository).findById(tmId);
    verifyNoInteractions(tuRepository);
  }

  @Test
  void existingTranslationMemoryDelegatesToRepository() {
    UUID tmId = UUID.randomUUID();
    SearchMatchIndicesQuery query =
        new SearchMatchIndicesQuery("hello", null, null, null, null, null, null, null);
    MatchedIndices expected = new MatchedIndices(List.of(1L, 3L), 7L);
    TranslationUnitMatchCriteria expectedCriteria =
        new TranslationUnitMatchCriteria(
            "hello",
            query.effectiveSearchMode(),
            query.effectiveSearchTargets(),
            null,
            query.effectiveFilterSearchMode(),
            query.effectiveFilterSearchTargets(),
            query.effectiveSort(),
            query.effectiveDir());
    TranslationMemory tm = new TranslationMemory("Test TM", "en-US", Set.of("ko-KR"));
    when(tmRepository.findById(tmId)).thenReturn(java.util.Optional.of(tm));
    when(tuRepository.matchIndicesByTm(tmId, expectedCriteria)).thenReturn(expected);

    MatchedIndices actual = useCase.execute(tmId, query);

    assertThat(actual).isEqualTo(expected);
    verify(tmRepository).findById(tmId);
    verify(checkResourceAccess).requireTranslationMemoryReadAccess(tm);
    verify(tuRepository).matchIndicesByTm(tmId, expectedCriteria);
  }

  @Test
  void missingSearchFailsWithPublicBadRequest() {
    UUID tmId = UUID.randomUUID();
    SearchMatchIndicesQuery query =
        new SearchMatchIndicesQuery("", null, null, null, null, null, null, null);

    assertThatThrownBy(() -> useCase.execute(tmId, query))
        .isInstanceOf(PublicBadRequestException.class)
        .hasMessage("search parameter is required");

    verifyNoInteractions(tmRepository, tuRepository, checkResourceAccess);
  }
}
