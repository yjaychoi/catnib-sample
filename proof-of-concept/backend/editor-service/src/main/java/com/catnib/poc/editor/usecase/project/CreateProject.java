package com.catnib.poc.editor.usecase.project;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.editor.dto.project.CreateProjectCommand;
import com.catnib.poc.editor.dto.project.ProjectSummary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Use case for creating a new project. */
@Service
@Transactional("editorTransactionManager")
public class CreateProject {

  private final ProjectRepository repository;

  public CreateProject(ProjectRepository repository) {
    this.repository = repository;
  }

  public ProjectSummary execute(CreateProjectCommand command) {
    Project project = repository.save(command.toEntity());
    return ProjectSummary.from(project);
  }
}
