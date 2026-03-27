package com.catnib.poc.editor;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.platform.UserIds;
import com.catnib.poc.platform.test.BaseSpringBootNoKafkaTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.annotation.DirtiesContext;

@BaseSpringBootNoKafkaTest(webEnvironment = WebEnvironment.NONE)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SeedersSystemUserTest extends AbstractEditorPostgresTest {

  private static final UUID PROJECT_A_ID = UUID.fromString("00000000-0000-0000-0000-000000000101");
  private static final UUID MOBILE_APP_LOCALIZATION_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000102");

  @Autowired private ProjectRepository repository;

  @Test
  void projectSeedersUseSystemUser() {
    List<Project> projects = repository.findAll();
    assertThat(projects).isNotEmpty();
    assertThat(projects)
        .extracting(Project::getId)
        .contains(PROJECT_A_ID, MOBILE_APP_LOCALIZATION_ID);
    assertThat(projects).extracting(Project::getCreatedByUserId).contains(UserIds.SYSTEM);
  }
}
