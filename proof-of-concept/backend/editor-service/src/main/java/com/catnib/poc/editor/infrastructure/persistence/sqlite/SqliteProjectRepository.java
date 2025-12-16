package com.catnib.poc.editor.infrastructure.persistence.sqlite;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.stereotype.Repository;

/**
 * SQLite-specific implementation of {@link ProjectRepository}.
 *
 * <p>Extends {@link SimpleJpaRepository} to inherit all standard JPA operations. Currently does not
 * add custom optimized methods, but provides the extension point for future SQLite-specific queries
 * using JdbcTemplate.
 */
@Repository
@Conditional(DesktopCondition.class)
public class SqliteProjectRepository extends SimpleJpaRepository<Project, UUID>
    implements ProjectRepository {

  public SqliteProjectRepository(EntityManager em) {
    super(Project.class, em);
  }
}
