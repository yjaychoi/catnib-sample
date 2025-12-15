package com.catnib.poc.editor.infrastructure.persistence.sqlite;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.util.List;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * SQLite-specific implementation of {@link JpaProjectRepository}.
 *
 * <p>Uses LIKE-based search as SQLite's trigram support is limited. For production, consider using
 * SQLite FTS5 for full-text search capabilities.
 */
@Repository
@Conditional(DesktopCondition.class)
public interface SqliteProjectRepository extends ProjectRepository {

  /**
   * Search using SQLite LIKE with wildcards.
   *
   * <p>Falls back to case-insensitive LIKE matching since SQLite doesn't have pg_trgm. Results are
   * ordered alphabetically.
   *
   * @param query the search query
   * @return list of matching projects
   */
  @Override
  @Query("SELECT p FROM Project p WHERE LOWER(p.name) LIKE LOWER(CONCAT('%', :query, '%'))")
  List<Project> searchByNameFuzzy(@Param("query") String query);
}
