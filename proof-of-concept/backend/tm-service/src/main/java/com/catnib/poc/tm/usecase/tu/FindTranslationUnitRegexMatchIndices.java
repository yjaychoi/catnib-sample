package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.common.pagination.MatchedIndices;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.dto.tu.ListTranslationUnitsQuery;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Use case for finding regex match indices in translation units. */
@Service
public class FindTranslationUnitRegexMatchIndices {

  private final TranslationUnitRepository repository;

  public FindTranslationUnitRegexMatchIndices(TranslationUnitRepository repository) {
    this.repository = repository;
  }

  public MatchedIndices execute(UUID tmId, ListTranslationUnitsQuery query) {
    return repository.regexMatchIndicesByTm(tmId, query);
  }
}
