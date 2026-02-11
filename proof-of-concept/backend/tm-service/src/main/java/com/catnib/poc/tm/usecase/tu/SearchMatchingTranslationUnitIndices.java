package com.catnib.poc.tm.usecase.tu;

import com.catnib.poc.common.exception.ResourceNotFoundException;
import com.catnib.poc.common.pagination.MatchedIndices;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tu.TranslationUnitRepository;
import com.catnib.poc.tm.dto.tu.SearchMatchIndicesQuery;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Use case for finding matching indices in translation units. */
@Service
public class SearchMatchingTranslationUnitIndices {

  private final TranslationMemoryRepository tmRepository;
  private final TranslationUnitRepository repository;

  public SearchMatchingTranslationUnitIndices(
      TranslationMemoryRepository tmRepository, TranslationUnitRepository repository) {
    this.tmRepository = tmRepository;
    this.repository = repository;
  }

  public MatchedIndices execute(UUID tmId, SearchMatchIndicesQuery query) {
    if (!tmRepository.existsById(tmId)) {
      throw new ResourceNotFoundException("TranslationMemory", tmId);
    }
    return repository.matchIndicesByTm(tmId, query);
  }
}
