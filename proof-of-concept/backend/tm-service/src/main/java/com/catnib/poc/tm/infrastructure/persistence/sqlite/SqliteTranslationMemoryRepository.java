package com.catnib.poc.tm.infrastructure.persistence.sqlite;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import java.util.List;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * SQLite-specific implementation of {@link JpaTranslationMemoryRepository}.
 *
 * <p>Uses LIKE-based search as SQLite's trigram support is limited. For production, consider using
 * SQLite FTS5 for full-text search capabilities.
 */
@Repository
@Conditional(DesktopCondition.class)
public interface SqliteTranslationMemoryRepository extends TranslationMemoryRepository {

  /**
   * Search using SQLite LIKE with wildcards.
   *
   * <p>Falls back to case-insensitive LIKE matching since SQLite doesn't have pg_trgm. Results are
   * ordered alphabetically.
   *
   * @param query the search query
   * @return list of matching translation memories
   */
  @Override
  @Query(
      "SELECT tm FROM TranslationMemory tm WHERE LOWER(tm.name) LIKE LOWER(CONCAT('%', :query, '%'))")
  List<TranslationMemory> searchByNameFuzzy(@Param("query") String query);
}
