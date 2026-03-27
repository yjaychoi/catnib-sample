package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.pagination.PageOf;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitListCriteria;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Use case for listing translation units with offset pagination. */
@Service
@Transactional(readOnly = true)
public class ListTranslationUnits {

  private final TranslationMemoryRepository tmRepository;
  private final TranslationUnitRepository tuRepository;
  private final CheckResourceAccess checkResourceAccess;

  public ListTranslationUnits(
      TranslationMemoryRepository tmRepository,
      TranslationUnitRepository tuRepository,
      CheckResourceAccess checkResourceAccess) {
    this.tmRepository = tmRepository;
    this.tuRepository = tuRepository;
    this.checkResourceAccess = checkResourceAccess;
  }

  /**
   * Lists translation units for a given TM.
   *
   * @throws ResourceNotFoundException if TM not found
   */
  public PageOf<TranslationUnitSummary> execute(UUID tmId, ListTranslationUnitsQuery query) {
    TranslationMemory tm =
        tmRepository
            .findById(tmId)
            .orElseThrow(() -> new ResourceNotFoundException("TranslationMemory", tmId));
    checkResourceAccess.requireTranslationMemoryReadAccess(tm);

    TranslationUnitListCriteria criteria =
        new TranslationUnitListCriteria(
            query.effectiveOffset(),
            query.effectiveLimit(),
            query.effectiveSort(),
            query.effectiveDir(),
            query.search() == null || query.search().isBlank() ? null : query.search(),
            query.effectiveMode(),
            query.effectiveSearchTargets());

    PageOf<com.catnib.poc.tm.domain.tu.query.TranslationUnitListItem> page =
        tuRepository.listByTm(tmId, criteria);
    return PageOf.from(
        page.offset(),
        page.limit(),
        page.total(),
        page.items().stream().map(TranslationUnitSummary::fromQueryItem).toList());
  }
}
