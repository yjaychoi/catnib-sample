package com.catnib.poc.editor.infrastructure.persistence.postgresql;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.util.List;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL-specific implementation of {@link JpaProjectRepository}.
 *
 * <p>Uses pg_trgm extension for fuzzy text search. The pg_trgm module provides functions and
 * operators for determining the similarity of alphanumeric text based on trigram matching.
 *
 * <p>Requires pg_trgm extension to be enabled: {@code CREATE EXTENSION IF NOT EXISTS pg_trgm;}
 */
@Repository
@Conditional(SaasCondition.class)
public interface PostgresProjectRepository extends ProjectRepository {

  /**
   * Fuzzy search using PostgreSQL pg_trgm similarity.
   *
   * <p>Uses the {@code %} operator for trigram similarity matching. Results are ordered by
   * similarity score (most similar first).
   *
   * @param query the search query
   * @return list of matching projects, ordered by similarity
   */
  @Override
  @Query(
      value =
          "SELECT p.* FROM projects p "
              + "WHERE p.name OPERATOR(public.%) :query "
              + "ORDER BY public.similarity(p.name, :query) DESC",
      nativeQuery = true)
  List<Project> searchByNameFuzzy(@Param("query") String query);
}
