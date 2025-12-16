package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.common.pagination.SeekPage;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import com.catnib.poc.tm.dto.tu.TranslationUnitSummary;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Use case for listing translation units with keyset pagination. */
@Service
public class ListTranslationUnits {

  private final TranslationUnitRepository repository;

  public ListTranslationUnits(TranslationUnitRepository repository) {
    this.repository = repository;
  }

  public SeekPage<TranslationUnitSummary> execute(UUID tmId, ListTranslationUnitsQuery query) {
    return repository.listByTm(tmId, query);
  }
}
