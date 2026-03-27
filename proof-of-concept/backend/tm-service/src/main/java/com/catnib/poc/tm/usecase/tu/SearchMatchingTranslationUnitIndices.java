package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.platform.exception.PublicBadRequestException;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.platform.pagination.MatchedIndices;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.domain.tu.query.TranslationUnitMatchCriteria;
import com.catnib.poc.tm.dto.tu.SearchMatchIndicesQuery;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Use case for finding matching indices in translation units. */
@Service
@Transactional(readOnly = true)
public class SearchMatchingTranslationUnitIndices {

  private final TranslationMemoryRepository tmRepository;
  private final TranslationUnitRepository repository;
  private final CheckResourceAccess checkResourceAccess;

  public SearchMatchingTranslationUnitIndices(
      TranslationMemoryRepository tmRepository,
      TranslationUnitRepository repository,
      CheckResourceAccess checkResourceAccess) {
    this.tmRepository = tmRepository;
    this.repository = repository;
    this.checkResourceAccess = checkResourceAccess;
  }

  public MatchedIndices execute(UUID tmId, SearchMatchIndicesQuery query) {
    if (query.search() == null || query.search().isBlank()) {
      throw new PublicBadRequestException("search parameter is required");
    }

    TranslationMemory tm =
        tmRepository
            .findById(tmId)
            .orElseThrow(() -> new ResourceNotFoundException("TranslationMemory", tmId));
    checkResourceAccess.requireTranslationMemoryReadAccess(tm);
    return repository.matchIndicesByTm(
        tmId,
        new TranslationUnitMatchCriteria(
            query.search(),
            query.effectiveSearchMode(),
            query.effectiveSearchTargets(),
            query.hasFilter() ? query.filterSearch() : null,
            query.effectiveFilterSearchMode(),
            query.effectiveFilterSearchTargets(),
            query.effectiveSort(),
            query.effectiveDir()));
  }
}
