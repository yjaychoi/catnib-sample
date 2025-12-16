package com.catnib.poc.tm.infrastructure.persistence.sqlite;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.stereotype.Repository;

/**
 * SQLite-specific implementation of {@link TranslationMemoryRepository}.
 *
 * <p>Extends {@link SimpleJpaRepository} to inherit all standard JPA operations. Currently does not
 * add custom optimized methods, but provides the extension point for future SQLite-specific queries
 * using JdbcTemplate.
 */
@Repository
@Conditional(DesktopCondition.class)
public class SqliteTranslationMemoryRepository extends SimpleJpaRepository<TranslationMemory, UUID>
    implements TranslationMemoryRepository {

  public SqliteTranslationMemoryRepository(EntityManager em) {
    super(TranslationMemory.class, em);
  }
}
