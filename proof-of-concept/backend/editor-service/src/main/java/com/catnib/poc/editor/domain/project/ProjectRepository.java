package com.catnib.poc.editor.domain.project;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;

/**
 * Repository for {@link Project} persistence operations.
 *
 * <p>Extends {@link JpaSpecificationExecutor} to support dynamic queries via {@link
 * ProjectSpecifications}.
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
public interface ProjectRepository
    extends JpaRepository<Project, UUID>, JpaSpecificationExecutor<Project> {

  /**
   * Searches for projects by name using fuzzy matching.
   *
   * <p>Implementation is database-specific and provided by classes in {@code
   * infrastructure/persistence/}.
   *
   * @param query the search query
   * @return list of matching projects, ordered by relevance
   */
  List<Project> searchByNameFuzzy(String query);
}
