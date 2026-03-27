package com.catnib.poc.editor.usecase.project;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import com.catnib.poc.editor.usecase.authz.CheckResourceAccess;
import com.catnib.poc.platform.exception.ResourceNotFoundException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Use case for retrieving a single project by ID. */
@Service
@Transactional(readOnly = true)
public class GetProject {

  private final ProjectRepository repository;
  private final CheckResourceAccess checkResourceAccess;

  public GetProject(ProjectRepository repository, CheckResourceAccess checkResourceAccess) {
    this.repository = repository;
    this.checkResourceAccess = checkResourceAccess;
  }

  public ProjectSummary execute(UUID id) {
    Project project =
        repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Project", id));
    checkResourceAccess.requireProjectReadAccess(project);
    return ProjectSummary.from(project);
  }
}
