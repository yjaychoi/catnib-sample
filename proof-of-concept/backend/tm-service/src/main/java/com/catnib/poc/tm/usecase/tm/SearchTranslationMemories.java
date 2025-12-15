package com.catnib.poc.tm.usecase.tm;

import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import com.catnib.poc.tm.dto.tm.TranslationMemorySummary;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Use case for searching translation memories by name using fuzzy matching.
 *
 * <p>Uses database-specific implementations for optimal search performance:
 *
 * <ul>
 *   <li>PostgreSQL (SaaS): pg_trgm trigram matching for similarity-based search
 *   <li>SQLite (Desktop): LIKE-based search with wildcards
 * </ul>
 */
@Service
public class SearchTranslationMemories {

  private final TranslationMemoryRepository repository;

  public SearchTranslationMemories(TranslationMemoryRepository repository) {
    this.repository = repository;
  }

  public List<TranslationMemorySummary> execute(String query) {
    return repository.searchByNameFuzzy(query).stream()
        .map(TranslationMemorySummary::from)
        .toList();
  }
}
