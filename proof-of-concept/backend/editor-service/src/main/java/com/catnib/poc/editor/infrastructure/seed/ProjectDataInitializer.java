package com.catnib.poc.editor.infrastructure.seed;

import com.catnib.poc.common.UserIds;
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
      if (repository.count() == 0) {
        repository.saveAll(
            List.of(
                new Project("Website Redesign", UserIds.SYSTEM),
                new Project("Mobile App Localization", UserIds.SYSTEM)));
      }
    };
  }
}

