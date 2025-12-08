package com.catnib.poc.editor.web;

import com.catnib.poc.editor.domain.Project;
import com.catnib.poc.editor.domain.ProjectRepository;
import com.catnib.poc.editor.domain.ProjectSpecifications;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/projects")
class ProjectController {

    private final ProjectRepository repository;

    ProjectController(ProjectRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    List<Project> list(@RequestParam(name = "name", required = false) String name) {
        Specification<Project> spec = null;
        if (name != null && !name.isBlank()) {
            spec = Specification.where(ProjectSpecifications.nameEquals(name));
        }
        return spec == null ? repository.findAll() : repository.findAll(spec);
    }

    @PostMapping
    Project create(@RequestBody Project project) {
        return repository.save(project);
    }
}
