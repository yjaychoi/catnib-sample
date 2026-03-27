package com.catnib.poc.editor.infrastructure.persistence.postgresql;

import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import com.catnib.poc.platform.SaasCondition;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL-specific implementation of {@link ProjectRepository}.
 *
 * <p>Extends {@link SimpleJpaRepository} to inherit all standard JPA operations. Currently does not
 * add custom optimized methods, but provides the extension point for future PostgreSQL-specific
 * queries using JdbcTemplate.
 */
@Repository
@Conditional(SaasCondition.class)
public class PostgresProjectRepository extends SimpleJpaRepository<Project, UUID>
    implements ProjectRepository {

  @SuppressWarnings("unused") // Available for future JdbcTemplate queries
  private final JdbcTemplate jdbc;

  public PostgresProjectRepository(EntityManager em, DataSource dataSource) {
    super(Project.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
  }
}
