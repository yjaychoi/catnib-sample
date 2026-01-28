package com.catnib.poc.editor.infrastructure.seed;

import com.catnib.poc.common.TenantIds;
import com.catnib.poc.common.rls.TenantContext;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import java.util.List;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Seeds initial project data for development and testing. */
@Configuration
class ProjectDataInitializer {

  @Bean
  CommandLineRunner seedProjects(ProjectRepository repository) {
    return args -> {
      // Set tenant context for seeding (RLS requires it)
      TenantContext.set(TenantIds.DEFAULT_TENANT);
      try {
        if (repository.count() == 0) {
          repository.saveAll(
              List.of(new Project("Project A"), new Project("Mobile App Localization")));
        }
      } finally {
        TenantContext.clear();
      }
    };
  }
}
