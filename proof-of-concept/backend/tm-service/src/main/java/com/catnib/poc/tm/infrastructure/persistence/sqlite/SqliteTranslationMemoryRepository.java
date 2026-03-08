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
import org.springframework.transaction.annotation.Transactional;

/**
 * SQLite-specific implementation of {@link TranslationMemoryRepository}.
 *
 * <p>Extends {@link SimpleJpaRepository} to inherit all standard JPA operations. Currently does not
 * add custom optimized methods, but provides the extension point for future SQLite-specific queries
 * using JdbcTemplate.
 *
 * <p>Uses {@code @Qualifier("tmEntityManager")} and {@code @Qualifier("tmDataSource")} in desktop
 * bundle context to inject the TM-specific EntityManager and DataSource.
 *
 * <p>Annotated with {@code @Transactional("tmTransactionManager")} to ensure all inherited {@link
 * SimpleJpaRepository} methods use the correct transaction manager.
 *
 * <p><strong>Note:</strong> All queries are automatically filtered by @TenantId. Final
 * owner/role/bypass authorization is enforced in the TM authz use case, not by tenant existence
 * alone.
 */
@Repository
@Conditional(DesktopCondition.class)
@Transactional("tmTransactionManager")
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
