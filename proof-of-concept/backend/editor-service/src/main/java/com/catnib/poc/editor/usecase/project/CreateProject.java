package com.catnib.poc.editor.usecase.project;

import com.catnib.poc.common.UserIds;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.project.CreateProjectCommand;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Use case for creating a new project. */
@Service
@Transactional
public class CreateProject {

  private final ProjectRepository repository;

  public CreateProject(ProjectRepository repository) {
    this.repository = repository;
  }

  public ProjectSummary execute(CreateProjectCommand command) {
    // TODO: Replace with authenticated user ID from security context
    Project project = repository.save(command.toEntity(UserIds.SYSTEM));
    return ProjectSummary.from(project);
  }
}

