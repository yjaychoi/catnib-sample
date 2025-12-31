package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.common.UserIds;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tm.CreateTranslationMemoryCommand;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Use case for creating a new translation memory. */
@Service
@Transactional("tmTransactionManager")
public class CreateTranslationMemory {

  private final TranslationMemoryRepository repository;

  public CreateTranslationMemory(TranslationMemoryRepository repository) {
    this.repository = repository;
  }

  public TranslationMemorySummary execute(CreateTranslationMemoryCommand command) {
    // TODO: Replace with authenticated user ID from security context
    TranslationMemory tm = repository.save(command.toEntity(UserIds.SYSTEM));
    return TranslationMemorySummary.from(tm);
  }
}

