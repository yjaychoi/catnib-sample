package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.platform.exception.ResourceNotFoundException;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import com.catnib.poc.tm.usecase.authz.CheckResourceAccess;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Use case for retrieving a single translation memory by ID. */
@Service
@Transactional(readOnly = true)
public class GetTranslationMemory {

  private final TranslationMemoryRepository repository;
  private final CheckResourceAccess checkResourceAccess;

  public GetTranslationMemory(
      TranslationMemoryRepository repository, CheckResourceAccess checkResourceAccess) {
    this.repository = repository;
    this.checkResourceAccess = checkResourceAccess;
  }

  public TranslationMemorySummary execute(UUID id) {
    TranslationMemory tm =
        repository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("TranslationMemory", id));
    checkResourceAccess.requireTranslationMemoryReadAccess(tm);
    return TranslationMemorySummary.from(tm);
  }
}
