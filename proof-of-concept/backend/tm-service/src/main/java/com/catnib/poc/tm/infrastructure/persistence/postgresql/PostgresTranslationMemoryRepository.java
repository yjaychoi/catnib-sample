package com.catnib.poc.tm.infrastructure.persistence.postgresql;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import java.util.List;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL-specific implementation of {@link JpaTranslationMemoryRepository}.
 *
 * <p>Uses pg_trgm extension for fuzzy text search. The pg_trgm module provides functions and
 * operators for determining the similarity of alphanumeric text based on trigram matching.
 *
 * <p>Requires pg_trgm extension to be enabled: {@code CREATE EXTENSION IF NOT EXISTS pg_trgm;}
 */
@Repository
@Conditional(SaasCondition.class)
public interface PostgresTranslationMemoryRepository extends TranslationMemoryRepository {

  /**
   * Fuzzy search using PostgreSQL pg_trgm similarity.
   *
   * <p>Uses the {@code %} operator for trigram similarity matching. Results are ordered by
   * similarity score (most similar first).
   *
   * @param query the search query
   * @return list of matching translation memories, ordered by similarity
   */
  @Override
  @Query(
      value =
          "SELECT tm.* FROM translation_memories tm "
              + "WHERE tm.name OPERATOR(public.%) :query "
              + "ORDER BY public.similarity(tm.name, :query) DESC",
      nativeQuery = true)
  List<TranslationMemory> searchByNameFuzzy(@Param("query") String query);
}
