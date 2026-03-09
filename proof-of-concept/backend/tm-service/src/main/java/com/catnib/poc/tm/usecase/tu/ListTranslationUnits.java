package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.common.exception.ResourceNotFoundException;
import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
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
    return tuRepository.listByTm(tmId, query);
  }
}
