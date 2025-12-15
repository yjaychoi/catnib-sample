package com.catnib.poc.editor.usecase.project;

import com.catnib.poc.common.exception.ResourceNotFoundException;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Use case for retrieving a single project by ID. */
@Service
public class GetProject {

  private final ProjectRepository repository;

  public GetProject(ProjectRepository repository) {
    this.repository = repository;
  }

  public ProjectSummary execute(UUID id) {
    return repository
        .findById(id)
        .map(ProjectSummary::from)
        .orElseThrow(() -> new ResourceNotFoundException("Project not found with id: " + id));
  }
}
