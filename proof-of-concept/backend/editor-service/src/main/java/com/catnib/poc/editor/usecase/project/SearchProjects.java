package com.catnib.poc.editor.usecase.project;

import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Use case for searching projects by name using fuzzy matching.
 *
 * <p>Uses database-specific implementations for optimal search performance:
 *
 * <ul>
 *   <li>PostgreSQL (SaaS): pg_trgm trigram matching for similarity-based search
 *   <li>SQLite (Desktop): LIKE-based search with wildcards
 * </ul>
 */
@Service
public class SearchProjects {

  private final ProjectRepository repository;

  public SearchProjects(ProjectRepository repository) {
    this.repository = repository;
  }

  public List<ProjectSummary> execute(String query) {
    return repository.searchByNameFuzzy(query).stream().map(ProjectSummary::from).toList();
  }
}
