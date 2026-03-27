package com.catnib.poc.tm.infrastructure.persistence.sqlite;

import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.jpa.SecurityTenantResolver;
import com.catnib.poc.tm.domain.tm.TranslationMemory;
import com.catnib.poc.tm.domain.tm.TranslationMemoryRepository;
import jakarta.persistence.EntityManager;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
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

  private final SecurityTenantResolver tenantResolver;

  public SqliteTranslationMemoryRepository(
      @Qualifier("tmEntityManager") EntityManager em,
      @Qualifier("tmDataSource") DataSource dataSource,
      SecurityTenantResolver tenantResolver) {
    super(TranslationMemory.class, em);
    this.jdbc = new JdbcTemplate(dataSource);
    this.tenantResolver = tenantResolver;
  }

  @Override
  public Map<UUID, Set<String>> findTargetLangsByTmIds(Collection<UUID> tmIds) {
    if (tmIds.isEmpty()) {
      return Map.of();
    }

    String placeholders = String.join(",", java.util.Collections.nCopies(tmIds.size(), "?"));
    String sql =
        "SELECT tm_id, target_lang FROM translation_memory_target_langs "
            + "WHERE tenant_id = ? AND tm_id IN ("
            + placeholders
            + ") ORDER BY tm_id, target_lang";

    ArrayList<Object> params = new ArrayList<>();
    params.add(uuidToBytes(tenantResolver.getCurrentTenant()));
    for (UUID tmId : tmIds) {
      params.add(uuidToBytes(tmId));
    }

    Map<UUID, Set<String>> targetLangsByTmId = new LinkedHashMap<>();
    jdbc.query(
        sql,
        params.toArray(),
        (RowCallbackHandler)
            rs ->
                targetLangsByTmId
                    .computeIfAbsent(
                        bytesToUuid(rs.getBytes("tm_id")), ignored -> new LinkedHashSet<>())
                    .add(rs.getString("target_lang")));
    return targetLangsByTmId;
  }

  private byte[] uuidToBytes(UUID uuid) {
    ByteBuffer buffer = ByteBuffer.allocate(16);
    buffer.putLong(uuid.getMostSignificantBits());
    buffer.putLong(uuid.getLeastSignificantBits());
    return buffer.array();
  }

  private UUID bytesToUuid(byte[] bytes) {
    ByteBuffer buffer = ByteBuffer.wrap(bytes);
    return new UUID(buffer.getLong(), buffer.getLong());
  }
}
