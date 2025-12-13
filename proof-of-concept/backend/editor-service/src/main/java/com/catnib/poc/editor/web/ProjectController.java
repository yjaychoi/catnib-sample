package com.catnib.poc.editor.web;

import com.catnib.poc.editor.domain.Project;
import com.catnib.poc.editor.domain.ProjectRepository;
import com.catnib.poc.editor.domain.ProjectSpecifications;
import com.catnib.poc.editor.web.dto.ProjectRequest;
import com.catnib.poc.editor.web.dto.ProjectResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for managing {@link Project} entities.
 * <p>
 * Provides endpoints for creating and listing projects with optional filtering.
 */
@RestController
@RequestMapping("/api/v1/projects")
public class ProjectController {

    private final ProjectRepository repository;

    ProjectController(ProjectRepository repository) {
        this.repository = repository;
    }

    @Operation(operationId = "getApiV1Projects")
    @GetMapping
    List<ProjectResponse> list(@RequestParam(name = "name", required = false) String name) {
        Specification<Project> spec = null;
        if (name != null && !name.isBlank()) {
            spec = Specification.where(ProjectSpecifications.nameEquals(name));
        }
        List<Project> entities = spec == null ? repository.findAll() : repository.findAll(spec);
        return entities.stream().map(ProjectResponse::fromEntity).toList();
    }

    @Operation(operationId = "createApiV1Project")
    @PostMapping
    ProjectResponse create(@RequestBody @Valid ProjectRequest request) {
        Project entity = repository.save(request.toEntity());
        return ProjectResponse.fromEntity(entity);
    }
}
