package com.catnib.poc.tm.domain.tm;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;

/**
 * Repository for {@link TranslationMemory} persistence operations.
 *
 * <p>Extends {@link JpaSpecificationExecutor} to support dynamic queries via {@link
 * TranslationMemorySpecifications}.
 *
 * <p>The {@link #searchByNameFuzzy(String)} method has database-specific implementations:
 *
 * <ul>
 *   <li>PostgreSQL: Uses pg_trgm for trigram-based fuzzy matching
 *   <li>SQLite: Falls back to LIKE-based search
 * </ul>
 *
 * <p>This interface is not directly instantiated by Spring Data. Concrete implementations are
 * provided by database-specific interfaces in {@code infrastructure/persistence/}.
 */
@NoRepositoryBean
public interface TranslationMemoryRepository
    extends JpaRepository<TranslationMemory, UUID>, JpaSpecificationExecutor<TranslationMemory> {

  /**
   * Searches for translation memories by name using fuzzy matching.
   *
   * <p>Implementation is database-specific and provided by classes in {@code
   * infrastructure/persistence/}.
   *
   * @param query the search query
   * @return list of matching translation memories, ordered by relevance
   */
  List<TranslationMemory> searchByNameFuzzy(String query);
}
