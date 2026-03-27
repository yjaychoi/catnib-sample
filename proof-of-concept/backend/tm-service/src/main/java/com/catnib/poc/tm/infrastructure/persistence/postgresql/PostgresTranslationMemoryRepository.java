package com.catnib.poc.tm.infrastructure.persistence.postgresql;

import com.catnib.poc.platform.SaasCondition;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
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

  @Override
  public Map<UUID, Set<String>> findTargetLangsByTmIds(Collection<UUID> tmIds) {
    if (tmIds.isEmpty()) {
      return Map.of();
    }

    String placeholders = String.join(",", java.util.Collections.nCopies(tmIds.size(), "?"));
    String sql =
        "SELECT tm_id, target_lang FROM translation_memory_target_langs "
            + "WHERE tm_id IN ("
            + placeholders
            + ") ORDER BY tm_id, target_lang";

    Map<UUID, Set<String>> targetLangsByTmId = new LinkedHashMap<>();
    jdbc.query(
        sql,
        tmIds.toArray(),
        (RowCallbackHandler)
            rs ->
                targetLangsByTmId
                    .computeIfAbsent(
                        UUID.fromString(rs.getString("tm_id")), ignored -> new LinkedHashSet<>())
                    .add(rs.getString("target_lang")));
    return targetLangsByTmId;
  }
}
