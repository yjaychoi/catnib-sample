package com.catnib.poc.editor.domain.project;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.NoRepositoryBean;

/**
 * Repository for {@link Project} persistence operations.
 *
 * <p>Extends {@link JpaSpecificationExecutor} to support dynamic queries via {@link
 * ProjectSpecifications} and keyset pagination using Spring Data's Scroll API.
 *
 * <p>This interface is not directly instantiated by Spring Data. Concrete implementations are
 * provided by database-specific classes in {@code infrastructure/persistence/}.
 *
 * @see Project
 */
@NoRepositoryBean
public interface ProjectRepository
    extends JpaRepository<Project, UUID>, JpaSpecificationExecutor<Project> {}
