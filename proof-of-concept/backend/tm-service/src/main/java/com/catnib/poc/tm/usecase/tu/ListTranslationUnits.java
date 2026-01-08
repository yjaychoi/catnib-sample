package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.common.exception.ResourceNotFoundException;
import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Use case for listing translation units with offset pagination. */
@Service
public class ListTranslationUnits {

  private final TranslationMemoryRepository tmRepository;
  private final TranslationUnitRepository tuRepository;

  public ListTranslationUnits(
      TranslationMemoryRepository tmRepository, TranslationUnitRepository tuRepository) {
    this.tmRepository = tmRepository;
    this.tuRepository = tuRepository;
  }

  /**
   * Lists translation units for a given TM.
   *
   * @throws ResourceNotFoundException if TM not found
   */
  public PageOf<TranslationUnitSummary> execute(UUID tmId, ListTranslationUnitsQuery query) {
    if (!tmRepository.existsById(tmId)) {
      throw new ResourceNotFoundException("TranslationMemory", tmId);
    }
    return tuRepository.listByTm(tmId, query);
  }
}
