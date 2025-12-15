package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.tm.TranslationMemorySpecifications;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

/** Use case for listing translation memories with optional filtering. */
@Service
public class ListTranslationMemories {

  private final TranslationMemoryRepository repository;

  public ListTranslationMemories(TranslationMemoryRepository repository) {
    this.repository = repository;
  }

  public List<TranslationMemorySummary> execute(@Nullable String nameFilter) {
    Specification<TranslationMemory> spec = null;
    if (nameFilter != null && !nameFilter.isBlank()) {
      spec = Specification.where(TranslationMemorySpecifications.nameEquals(nameFilter));
    }
    List<TranslationMemory> entities =
        spec == null ? repository.findAll() : repository.findAll(spec);
    return entities.stream().map(TranslationMemorySummary::from).toList();
  }
}
