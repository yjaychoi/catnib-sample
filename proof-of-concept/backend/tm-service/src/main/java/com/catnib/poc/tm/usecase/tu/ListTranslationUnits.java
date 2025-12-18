package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.common.pagination.PageOf;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Use case for listing translation units with offset pagination. */
@Service
public class ListTranslationUnits {

  private final TranslationUnitRepository repository;

  public ListTranslationUnits(TranslationUnitRepository repository) {
    this.repository = repository;
  }

  public PageOf<TranslationUnitSummary> execute(UUID tmId, ListTranslationUnitsQuery query) {
    return repository.listByTm(tmId, query);
  }
}
