package com.catnib.poc.tm.usecase.tu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitVariant;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListCriteria;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListItem;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ListTranslationUnitsTest {

  private final TranslationMemoryRepository tmRepository = mock(TranslationMemoryRepository.class);
  private final TranslationUnitRepository tuRepository = mock(TranslationUnitRepository.class);
  private final CheckResourceAccess checkResourceAccess = mock(CheckResourceAccess.class);
  private final ListTranslationUnits useCase =
      new ListTranslationUnits(tmRepository, tuRepository, checkResourceAccess);

  @Test
  void translatesQueryToNeutralCriteriaAndMapsSummaries() {
    UUID tmId = UUID.randomUUID();
    TranslationMemory tm = new TranslationMemory("TM", "en-US", Set.of("ko-KR"));
    when(tmRepository.findById(tmId)).thenReturn(java.util.Optional.of(tm));

    ListTranslationUnitsQuery query =
        new ListTranslationUnitsQuery(5, 10, null, null, "hello", null, null);
    TranslationUnitListCriteria expectedCriteria =
        new TranslationUnitListCriteria(
            query.effectiveOffset(),
            query.effectiveLimit(),
            query.effectiveSort(),
            query.effectiveDir(),
            "hello",
            query.effectiveMode(),
            query.effectiveSearchTargets());

    TranslationUnitListItem item =
        new TranslationUnitListItem(
            UUID.randomUUID(),
            tmId,
            "tm_hello",
            "en-US",
            "Hello",
            Set.of(new TranslationUnitVariant("ko-KR", "안녕")),
            UUID.randomUUID(),
            UUID.randomUUID(),
            Instant.parse("2026-03-25T00:00:00Z"),
            Instant.parse("2026-03-25T00:00:01Z"));
    when(tuRepository.listByTm(tmId, expectedCriteria))
        .thenReturn(PageOf.from(5, 10, 1, List.of(item)));

    PageOf<TranslationUnitSummary> page = useCase.execute(tmId, query);

    assertThat(page.offset()).isEqualTo(5);
    assertThat(page.limit()).isEqualTo(10);
    assertThat(page.total()).isEqualTo(1);
    assertThat(page.items())
        .singleElement()
        .satisfies(
            summary -> {
              assertThat(summary.stringId()).isEqualTo("tm_hello");
              assertThat(summary.sourceSeg()).isEqualTo("Hello");
              assertThat(summary.variants())
                  .extracting(variant -> variant.targetLang())
                  .containsExactly("ko-KR");
              assertThat(summary.variants())
                  .extracting(variant -> variant.targetSeg())
                  .containsExactly("안녕");
            });
    verify(checkResourceAccess).requireTranslationMemoryReadAccess(tm);
    verify(tuRepository).listByTm(tmId, expectedCriteria);
  }
}
