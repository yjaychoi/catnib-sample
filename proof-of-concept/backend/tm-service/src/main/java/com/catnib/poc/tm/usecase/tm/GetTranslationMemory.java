package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.common.exception.ResourceNotFoundException;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Use case for retrieving a single translation memory by ID. */
@Service
public class GetTranslationMemory {

  private final TranslationMemoryRepository repository;

  public GetTranslationMemory(TranslationMemoryRepository repository) {
    this.repository = repository;
  }

  public TranslationMemorySummary execute(UUID id) {
    return repository
        .findById(id)
        .map(TranslationMemorySummary::from)
        .orElseThrow(
            () -> new ResourceNotFoundException("Translation Memory not found with id: " + id));
  }
}
