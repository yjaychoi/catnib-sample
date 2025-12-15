package com.catnib.poc.editor.usecase.project;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.domain.project.ProjectSpecifications;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

/** Use case for listing projects with optional filtering. */
@Service
public class ListProjects {

  private final ProjectRepository repository;

  public ListProjects(ProjectRepository repository) {
    this.repository = repository;
  }

  public List<ProjectSummary> execute(@Nullable String nameFilter) {
    Specification<Project> spec = null;
    if (nameFilter != null && !nameFilter.isBlank()) {
      spec = Specification.where(ProjectSpecifications.nameEquals(nameFilter));
    }
    List<Project> entities = spec == null ? repository.findAll() : repository.findAll(spec);
    return entities.stream().map(ProjectSummary::from).toList();
  }
}
