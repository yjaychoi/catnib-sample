package com.catnib.poc.editor;

import com.catnib.poc.editor.domain.Project;
import com.catnib.poc.editor.domain.ProjectRepository;
import java.util.List;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class ProjectDataInitializer {

    @Bean
    CommandLineRunner seedProjects(ProjectRepository repository) {
        return args -> {
            if (repository.count() == 0) {
                repository.saveAll(
                        List.of(
                                new Project("Website Redesign"),
                                new Project("Mobile App Localization")));
            }
        };
    }
}
