package com.catnib.poc.tm.infrastructure.persistence.postgresql;

import com.catnib.poc.common.SaasCondition;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL-specific implementation of {@link TranslationMemoryRepository}.
 *
 * <p>Extends {@link SimpleJpaRepository} to inherit all standard JPA operations. Currently does not
 * add custom optimized methods, but provides the extension point for future PostgreSQL-specific
 * queries using JdbcTemplate.
 *
 * <p><strong>Note:</strong> All queries are automatically filtered by @TenantId. Final
 * owner/role/bypass authorization is enforced in the TM authz use case, not by tenant existence
 * alone.
 */
@Repository
@Conditional(SaasCondition.class)
public class PostgresTranslationMemoryRepository
    extends SimpleJpaRepository<TranslationMemory, UUID> implements TranslationMemoryRepository {

  @SuppressWarnings("unused") // Available for future JdbcTemplate queries
  private final JdbcTemplate jdbc;

  public PostgresTranslationMemoryRepository(EntityManager em, DataSource dataSource) {
    super(TranslationMemory.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
  }
}
