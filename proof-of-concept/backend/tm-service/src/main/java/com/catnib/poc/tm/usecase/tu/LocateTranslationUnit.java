package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Use case for locating a translation unit and returning a window around it. */
@Service
public class LocateTranslationUnit {

  private final TranslationUnitRepository repository;

  public LocateTranslationUnit(TranslationUnitRepository repository) {
    this.repository = repository;
  }

  public SeekPage<TranslationUnitSummary> execute(
      UUID tmId, UUID anchorId, ListTranslationUnitsQuery query) {
    return repository.locateByTm(tmId, anchorId, query);
  }
}
