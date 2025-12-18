package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.common.pagination.SearchMatches;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Use case for finding search match indices in translation units. */
@Service
public class SearchTranslationUnitMatches {

  private final TranslationUnitRepository repository;

  public SearchTranslationUnitMatches(TranslationUnitRepository repository) {
    this.repository = repository;
  }

  public SearchMatches execute(UUID tmId, ListTranslationUnitsQuery query) {
    return repository.matchesByTm(tmId, query);
  }
}
