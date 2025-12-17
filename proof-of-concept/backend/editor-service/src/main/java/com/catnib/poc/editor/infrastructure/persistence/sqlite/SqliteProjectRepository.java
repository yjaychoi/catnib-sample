package com.catnib.poc.editor.infrastructure.persistence.sqlite;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.editor.domain.project.Project;
import com.catnib.poc.editor.domain.project.ProjectRepository;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * SQLite-specific implementation of {@link ProjectRepository}.
 *
 * <p>Extends {@link SimpleJpaRepository} to inherit all standard JPA operations. Currently does not
 * add custom optimized methods, but provides the extension point for future SQLite-specific queries
 * using JdbcTemplate.
 *
 * <p>Uses {@code @Qualifier("editorEntityManager")} and {@code @Qualifier("editorDataSource")} in
 * desktop bundle context to inject the editor-specific EntityManager and DataSource.
 */
@Repository
@Conditional(DesktopCondition.class)
public class SqliteProjectRepository extends SimpleJpaRepository<Project, UUID>
    implements ProjectRepository {

  @SuppressWarnings("unused") // Available for future JdbcTemplate queries
  private final JdbcTemplate jdbc;

  public SqliteProjectRepository(
      @Qualifier("editorEntityManager") EntityManager em,
      @Qualifier("editorDataSource") DataSource dataSource) {
    super(Project.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
  }
}
