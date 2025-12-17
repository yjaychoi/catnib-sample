package com.catnib.poc.tm.infrastructure.persistence.sqlite;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * SQLite-specific implementation of {@link TranslationMemoryRepository}.
 *
 * <p>Extends {@link SimpleJpaRepository} to inherit all standard JPA operations. Currently does not
 * add custom optimized methods, but provides the extension point for future SQLite-specific queries
 * using JdbcTemplate.
 *
 * <p>Uses {@code @Qualifier("tmEntityManager")} and {@code @Qualifier("tmDataSource")} in desktop
 * bundle context to inject the TM-specific EntityManager and DataSource.
 */
@Repository
@Conditional(DesktopCondition.class)
public class SqliteTranslationMemoryRepository extends SimpleJpaRepository<TranslationMemory, UUID>
    implements TranslationMemoryRepository {

  @SuppressWarnings("unused") // Available for future JdbcTemplate queries
  private final JdbcTemplate jdbc;

  public SqliteTranslationMemoryRepository(
      @Qualifier("tmEntityManager") EntityManager em,
      @Qualifier("tmDataSource") DataSource dataSource) {
    super(TranslationMemory.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
  }
}
