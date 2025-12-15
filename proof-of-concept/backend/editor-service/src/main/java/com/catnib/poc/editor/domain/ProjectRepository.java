package com.catnib.poc.editor.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/**
 * Repository for {@link Project} persistence operations.
 *
 * <p>Extends {@link JpaSpecificationExecutor} to support dynamic queries via {@link
 * ProjectSpecifications}.
 */
public interface ProjectRepository
    extends JpaRepository<Project, UUID>, JpaSpecificationExecutor<Project> {}
