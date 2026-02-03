package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.UserIds;
import com.catnib.poc.common.test.BaseSpringBootTest;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.annotation.DirtiesContext;

@BaseSpringBootTest(webEnvironment = WebEnvironment.NONE)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SeedersSystemUserTest extends AbstractEditorPostgresTest {

  @Autowired private ProjectRepository repository;

  @Test
  void projectSeedersUseSystemUser() {
    List<Project> projects = repository.findAll();
    assertThat(projects).isNotEmpty();
    assertThat(projects).extracting(Project::getCreatedByUserId).contains(UserIds.SYSTEM);
  }
}
