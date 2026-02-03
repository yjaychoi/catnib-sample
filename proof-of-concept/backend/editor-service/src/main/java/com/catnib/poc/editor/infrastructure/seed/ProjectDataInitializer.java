package com.catnib.poc.editor.infrastructure.seed;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.security.PrincipalContext;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.util.List;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Seeds initial project data for development and testing. */
@Configuration
@ConditionalOnProperty(name = "catnib.seed.enabled", havingValue = "true", matchIfMissing = true)
class ProjectDataInitializer {

  @Bean
  CommandLineRunner seedProjects(ProjectRepository repository, PrincipalContext principalContext) {
    return args -> {
      principalContext.withSystemUserForTenant(
          TenantIds.DEFAULT_TENANT,
          () -> {
            if (repository.count() == 0) {
              repository.saveAll(
                  List.of(new Project("Project A"), new Project("Mobile App Localization")));
            }
          });
    };
  }
}
